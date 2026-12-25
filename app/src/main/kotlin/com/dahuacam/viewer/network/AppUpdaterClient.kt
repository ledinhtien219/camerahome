package com.dahuacam.viewer.network

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import com.dahuacam.viewer.logging.AppLogger
import com.dahuacam.viewer.model.UpdateReleaseInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

class AppUpdaterClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Checks an update endpoint that returns either:
     * 1) Custom version.json: { "versionCode": 7, "versionName": "2.3.0", "apkUrl": "...", "changelog": "...", "mandatory": false }
     * 2) GitHub Releases API: https://api.github.com/repos/<owner>/<repo>/releases/latest
     */
    suspend fun checkForUpdate(
        manifestUrl: String,
        currentVersionCode: Int,
        currentVersionName: String
    ): Result<UpdateReleaseInfo?> = withContext(Dispatchers.IO) {
        val cleanUrl = manifestUrl.trim()
        if (cleanUrl.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Chưa nhập đường dẫn kiểm tra cập nhật (version.json hoặc GitHub Releases)."))
        }
        if (!cleanUrl.startsWith("http://", ignoreCase = true) && !cleanUrl.startsWith("https://", ignoreCase = true)) {
            return@withContext Result.failure(IllegalArgumentException("Đường dẫn phải bắt đầu bằng http:// hoặc https://"))
        }

        try {
            val req = Request.Builder()
                .url(cleanUrl)
                .header("Accept", "application/json, application/vnd.github+json")
                .header("User-Agent", "CamLANViewer/$currentVersionName")
                .get()
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val msg = if (resp.code == 404 && cleanUrl.contains("api.github.com", ignoreCase = true)) {
                        "Không truy cập được GitHub Release (HTTP 404). Hãy chuyển repo sang Công khai (Public) và tạo ít nhất 1 Release kèm file .apk."
                    } else {
                        "Máy chủ cập nhật trả về lỗi HTTP ${resp.code}."
                    }
                    return@withContext Result.failure(Exception(msg))
                }
                val body = resp.body?.string().orEmpty()
                val release = parseReleaseJson(body)
                    ?: return@withContext Result.failure(Exception("Định dạng JSON cập nhật không hợp lệ hoặc chưa có file .apk."))

                val hasUpdate = isNewerVersion(
                    remoteCode = release.versionCode,
                    remoteName = release.versionName,
                    currentCode = currentVersionCode,
                    currentName = currentVersionName
                )
                AppLogger.i("UPDATE", "Kiểm tra cập nhật xong: hiện tại v$currentVersionName -> server v${release.versionName} (có bản mới: $hasUpdate)")
                Result.success(if (hasUpdate) release else null)
            }
        } catch (e: Exception) {
            AppLogger.e("UPDATE", "Lỗi kiểm tra cập nhật: ${e.localizedMessage ?: "Timeout"}")
            Result.failure(Exception("Không thể kiểm tra cập nhật: ${e.localizedMessage ?: "Mất kết nối"}"))
        }
    }

    suspend fun downloadApk(
        context: Context,
        release: UpdateReleaseInfo,
        onProgress: (progress: Float, downloadedMb: Float, totalMb: Float) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url(release.apkUrl.trim())
                .header("User-Agent", "CamLANViewer-Updater")
                .get()
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(Exception("Tải APK thất bại (HTTP ${resp.code})."))
                }
                val body = resp.body ?: return@withContext Result.failure(Exception("Dữ liệu tải về rỗng."))
                val totalBytes = body.contentLength()
                val totalMb = if (totalBytes > 0) totalBytes / (1024f * 1024f) else 0f

                val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
                val targetFile = File(updatesDir, "camlan-update-${release.versionName.replace(Regex("[^0-9A-Za-z._-]"), "_")}.apk")
                if (targetFile.exists()) targetFile.delete()

                var downloaded = 0L
                var lastEmitTime = 0L
                body.byteStream().use { input ->
                    FileOutputStream(targetFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read

                            val now = System.currentTimeMillis()
                            if (now - lastEmitTime >= 120L || downloaded == totalBytes) {
                                lastEmitTime = now
                                val pct = if (totalBytes > 0) (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
                                onProgress(pct, downloaded / (1024f * 1024f), totalMb)
                            }
                        }
                    }
                }

                // Verify APK ZIP magic header (PK\x03\x04) so corrupt HTML/error pages never get installed
                val validZipHeader = targetFile.length() > 1024 && targetFile.inputStream().use { fis ->
                    val magic = ByteArray(4)
                    fis.read(magic) == 4 &&
                        magic[0] == 0x50.toByte() &&
                        magic[1] == 0x4B.toByte() &&
                        magic[2] == 0x03.toByte() &&
                        magic[3] == 0x04.toByte()
                }
                if (!validZipHeader) {
                    targetFile.delete()
                    return@withContext Result.failure(Exception("File tải về không phải gói cài đặt Android (.apk) hợp lệ."))
                }

                onProgress(1f, downloaded / (1024f * 1024f), if (totalMb > 0f) totalMb else downloaded / (1024f * 1024f))
                Result.success(targetFile)
            }
        } catch (e: Exception) {
            Result.failure(Exception("Lỗi tải bản cập nhật: ${e.localizedMessage ?: "Bị gián đoạn"}"))
        }
    }

    fun canInstallPackages(context: Context): Boolean {
        return context.packageManager.canRequestPackageInstalls()
    }

    fun openInstallUnknownAppsSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    fun launchApkInstaller(context: Context, apkFile: File): Result<Unit> {
        return runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    internal fun parseReleaseJson(raw: String): UpdateReleaseInfo? {
        return runCatching {
            val obj = json.parseToJsonElement(raw).jsonObject

            // Format 1: Custom version.json
            val customApkUrl = obj["apkUrl"]?.jsonPrimitive?.content?.trim()
            if (!customApkUrl.isNullOrBlank()) {
                val versionCode = obj["versionCode"]?.jsonPrimitive?.intOrNull ?: 0
                val versionName = obj["versionName"]?.jsonPrimitive?.content?.trim().orEmpty().ifBlank { "Mới" }
                val changelog = obj["changelog"]?.jsonPrimitive?.content?.trim().orEmpty()
                val mandatory = obj["mandatory"]?.jsonPrimitive?.booleanOrNull ?: false
                return@runCatching UpdateReleaseInfo(
                    versionCode = versionCode,
                    versionName = versionName,
                    apkUrl = customApkUrl,
                    changelog = changelog,
                    mandatory = mandatory
                )
            }

            // Format 2: GitHub Releases Latest API JSON
            val tagName = obj["tag_name"]?.jsonPrimitive?.content?.trim().orEmpty()
            val assets = obj["assets"]?.jsonArray.orEmpty()
            val apkAssetUrl = assets.firstNotNullOfOrNull { el ->
                val url = el.jsonObject["browser_download_url"]?.jsonPrimitive?.content?.trim()
                url?.takeIf { it.endsWith(".apk", ignoreCase = true) }
            }
            if (!apkAssetUrl.isNullOrBlank() && tagName.isNotBlank()) {
                val cleanName = tagName.removePrefix("v").removePrefix("V")
                val bodyNotes = obj["body"]?.jsonPrimitive?.content?.trim().orEmpty()
                return@runCatching UpdateReleaseInfo(
                    versionCode = 0,
                    versionName = cleanName,
                    apkUrl = apkAssetUrl,
                    changelog = bodyNotes,
                    mandatory = false
                )
            }
            null
        }.getOrNull()
    }

    internal fun isNewerVersion(
        remoteCode: Int,
        remoteName: String,
        currentCode: Int,
        currentName: String
    ): Boolean {
        if (remoteCode > 0) {
            return remoteCode > currentCode
        }
        return compareSemVer(remoteName, currentName) > 0
    }

    internal fun compareSemVer(remote: String, current: String): Int {
        val rParts = remote.removePrefix("v").removePrefix("V").split(".").map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val cParts = current.removePrefix("v").removePrefix("V").split(".").map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val maxLen = maxOf(rParts.size, cParts.size)
        for (i in 0 until maxLen) {
            val r = rParts.getOrElse(i) { 0 }
            val c = cParts.getOrElse(i) { 0 }
            if (r != c) return r.compareTo(c)
        }
        return 0
    }
}
