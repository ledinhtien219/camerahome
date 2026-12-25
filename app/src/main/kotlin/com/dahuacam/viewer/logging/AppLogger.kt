package com.dahuacam.viewer.logging

import android.content.Context
import android.os.Build
import com.dahuacam.viewer.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class LogLevel(val tag: String) {
    INFO("INFO"),
    WARN("WARN"),
    ERROR("ERR"),
    CRASH("CRASH")
}

data class LogEntry(
    val id: Long,
    val timestamp: String,
    val level: LogLevel,
    val category: String,
    val message: String
)

data class DiagnosticHint(
    val title: String,
    val suggestion: String,
    val severity: LogLevel
)

object AppLogger {

    private const val MAX_ENTRIES = 300
    private val lock = Any()
    private val buffer = ArrayDeque<LogEntry>(MAX_ENTRIES)
    private var nextId = 1L
    private var initialized = false
    private var logFile: File? = null
    private var crashFile: File? = null

    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
    val entries: StateFlow<List<LogEntry>> = _entries.asStateFlow()

    private val _lastCrashReport = MutableStateFlow<String?>(null)
    val lastCrashReport: StateFlow<String?> = _lastCrashReport.asStateFlow()

    private val timeFormat = ThreadLocal.withInitial {
        SimpleDateFormat("HH:mm:ss", Locale.US)
    }
    private val fullDateFormat = ThreadLocal.withInitial {
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
    }

    fun init(context: Context) {
        synchronized(lock) {
            if (initialized) return
            initialized = true
            val appCtx = context.applicationContext
            logFile = File(appCtx.filesDir, "camlan_diagnostics.log")
            crashFile = File(appCtx.filesDir, "last_crash.txt")

            // Load previous crash if present
            runCatching {
                val cf = crashFile
                if (cf != null && cf.exists() && cf.length() > 0) {
                    val content = cf.readText(Charsets.UTF_8).trim()
                    if (content.isNotBlank()) {
                        _lastCrashReport.value = content
                    }
                }
            }

            // Load persisted recent log lines
            runCatching {
                val lf = logFile
                if (lf != null && lf.exists()) {
                    lf.readLines(Charsets.UTF_8).takeLast(MAX_ENTRIES).forEach { line ->
                        parsePersistedLine(line)?.let { buffer.addLast(it) }
                    }
                    _entries.value = buffer.toList().asReversed()
                }
            }

            installCrashHandler()
        }
        i("SYSTEM", "Khởi động CamLAN Viewer v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE}) trên ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE})")
    }

    private fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                val stack = redactSensitive(sw.toString()).take(6000)
                val ts = fullDateFormat.get()?.format(Date()) ?: ""
                val report = buildString {
                    appendLine("=== CRASH REPORT ($ts) ===")
                    appendLine("App: CamLAN Viewer v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})")
                    appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} | Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
                    appendLine("Thread: ${thread.name}")
                    appendLine("Exception: ${throwable.javaClass.name}: ${throwable.message}")
                    appendLine(stack)
                }
                crashFile?.writeText(report, Charsets.UTF_8)
                appendEntry(LogLevel.CRASH, "CRASH", "${throwable.javaClass.simpleName}: ${throwable.message ?: "Lỗi không xác định"}")
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    fun i(category: String, message: String) = appendEntry(LogLevel.INFO, category, message)
    fun w(category: String, message: String) = appendEntry(LogLevel.WARN, category, message)
    fun e(category: String, message: String) = appendEntry(LogLevel.ERROR, category, message)

    private fun appendEntry(level: LogLevel, category: String, rawMessage: String) {
        val safeMsg = redactSensitive(rawMessage).replace("\n", " | ")
        val ts = timeFormat.get()?.format(Date()) ?: "00:00:00"
        synchronized(lock) {
            val entry = LogEntry(
                id = nextId++,
                timestamp = ts,
                level = level,
                category = category,
                message = safeMsg
            )
            if (buffer.size >= MAX_ENTRIES) {
                buffer.removeFirst()
            }
            buffer.addLast(entry)
            _entries.value = buffer.toList().asReversed()

            runCatching {
                val lf = logFile ?: return@runCatching
                if (lf.exists() && lf.length() > 128 * 1024) {
                    val trimmed = buffer.joinToString("\n") { formatPersistLine(it) } + "\n"
                    lf.writeText(trimmed, Charsets.UTF_8)
                } else {
                    lf.appendText(formatPersistLine(entry) + "\n", Charsets.UTF_8)
                }
            }
        }
    }

    fun clearAll() {
        synchronized(lock) {
            buffer.clear()
            _entries.value = emptyList()
            _lastCrashReport.value = null
            runCatching { logFile?.delete() }
            runCatching { crashFile?.delete() }
        }
        i("SYSTEM", "Đã xóa nhật ký chẩn đoán.")
    }

    fun dismissLastCrash() {
        synchronized(lock) {
            _lastCrashReport.value = null
            runCatching { crashFile?.delete() }
        }
    }

    fun buildExportReport(wifiInfo: String): String {
        val snapshot = _entries.value.take(150)
        val crash = _lastCrashReport.value
        val ts = fullDateFormat.get()?.format(Date()) ?: ""
        return buildString {
            appendLine("=== CAMLAN VIEWER DIAGNOSTIC LOG ===")
            appendLine("Thời gian xuất: $ts")
            appendLine("Phiên bản: v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})")
            appendLine("Thiết bị: ${Build.MANUFACTURER} ${Build.MODEL} | Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("Mạng Wi-Fi: $wifiInfo")
            appendLine()
            if (!crash.isNullOrBlank()) {
                appendLine(crash)
                appendLine()
            }
            appendLine("=== NHẬT KÝ GẦN ĐÂY (${snapshot.size} dòng) ===")
            snapshot.forEach { e ->
                appendLine("[${e.timestamp}] [${e.level.tag}] [${e.category}] ${e.message}")
            }
        }
    }

    internal fun redactSensitive(input: String): String {
        var out = input
        out = out.replace(Regex("(rtsp://[^:@/\\s]+:)([^@/\\s]+)(@)"), "$1****$3")
        out = out.replace(Regex("(https?://[^:@/\\s]+:)([^@/\\s]+)(@)"), "$1****$3")
        out = out.replace(Regex("""(Authorization:\s*(?:Basic|Digest)\s+)[^\r\n]+""", RegexOption.IGNORE_CASE), "$1****")
        out = out.replace(Regex("""(password\s*[=:]\s*)[^\s&,"']+""", RegexOption.IGNORE_CASE), "$1****")
        return out
    }

    internal fun analyzeDiagnostics(
        entries: List<LogEntry>,
        lastCrash: String?
    ): List<DiagnosticHint> {
        val hints = mutableListOf<DiagnosticHint>()
        val recentText = entries.take(60).joinToString("\n") { "${it.category} ${it.message}" }.lowercase(Locale.US)

        if (!lastCrash.isNullOrBlank()) {
            hints += DiagnosticHint(
                title = "Phát hiện 1 lần ứng dụng bị văng trước đó",
                suggestion = "Bấm nút 'Copy Log' hoặc 'Chia sẻ' để gửi báo cáo chi tiết giúp sửa dứt điểm.",
                severity = LogLevel.CRASH
            )
        }
        if (recentText.contains("401") || recentText.contains("sai mật khẩu") || recentText.contains("sai safety")) {
            hints += DiagnosticHint(
                title = "Lỗi xác thực tài khoản / mã Code (401)",
                suggestion = "Kiểm tra lại Safety Code (Imou) hoặc Verification Code 6 ký tự viết HOA (Ezviz), không gõ dư dấu cách.",
                severity = LogLevel.ERROR
            )
        }
        if (recentText.contains("cổng rtsp") || recentText.contains("timeout") || recentText.contains("connection failed") || recentText.contains("không kết nối được")) {
            hints += DiagnosticHint(
                title = "Không chạm được cổng RTSP 554 của camera",
                suggestion = "Đảm bảo điện thoại chung Wi-Fi với camera. Với Ezviz: mở app Ezviz bật 'LAN Live View' và tắt 'Mã hóa hình ảnh'.",
                severity = LogLevel.ERROR
            )
        }
        if (recentText.contains("404") || recentText.contains("sai đường dẫn")) {
            hints += DiagnosticHint(
                title = "Đường dẫn luồng RTSP chưa khớp (404)",
                suggestion = "Vào tab Camera -> chạm vào camera lỗi -> bấm 'Kiểm tra & Tự dò đường dẫn RTSP' để app tự chọn luồng đúng.",
                severity = LogLevel.WARN
            )
        }
        if (recentText.contains("mediacodec") || recentText.contains("decoder") || recentText.contains("hevc") || recentText.contains("h265")) {
            hints += DiagnosticHint(
                title = "Quá tải bộ giải mã video phần cứng",
                suggestion = "Chuyển sang lưới 2×2 (4 cam/trang) để tránh vượt quá số luồng giải mã đồng thời của điện thoại, hoặc đặt chuẩn nén camera là H.264.",
                severity = LogLevel.WARN
            )
        }
        if (hints.isEmpty()) {
            hints += DiagnosticHint(
                title = "Hệ thống hoạt động ổn định",
                suggestion = "Chưa phát hiện lỗi nghiêm trọng nào trong nhật ký gần đây.",
                severity = LogLevel.INFO
            )
        }
        return hints
    }

    private fun formatPersistLine(entry: LogEntry): String =
        "${entry.timestamp}\t${entry.level.name}\t${entry.category}\t${entry.message}"

    private fun parsePersistedLine(line: String): LogEntry? {
        val parts = line.split("\t", limit = 4)
        if (parts.size < 4) return null
        val level = runCatching { LogLevel.valueOf(parts[1]) }.getOrDefault(LogLevel.INFO)
        return LogEntry(
            id = nextId++,
            timestamp = parts[0],
            level = level,
            category = parts[2],
            message = parts[3]
        )
    }
}
