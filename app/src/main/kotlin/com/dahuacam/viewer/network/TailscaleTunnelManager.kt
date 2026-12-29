package com.dahuacam.viewer.network

import android.content.Context
import android.net.ConnectivityManager
import com.dahuacam.viewer.logging.AppLogger
import com.dahuacam.viewer.model.AppSettings
import com.dahuacam.viewer.model.EmbeddedTailscaleState
import com.dahuacam.viewer.model.RemoteAccessMode
import com.dahuacam.viewer.model.TailscaleStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tsnetbridge.StatusCallback
import tsnetbridge.Tsnetbridge
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.ConcurrentHashMap

/**
 * Manages the embedded Tailscale (tsnet) userspace node directly inside CamLAN Viewer.
 * No external Tailscale Android app or Android VpnService permission is required:
 * RTSP, HTTP CGI, ONVIF PTZ, and Two-Way Audio traffic are transparently forwarded
 * through local 127.0.0.1 loopback sockets into the user's Tailscale tailnet.
 */
object TailscaleTunnelManager {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _status = MutableStateFlow(TailscaleStatus())
    val status: StateFlow<TailscaleStatus> = _status.asStateFlow()

    private val localPortCache = ConcurrentHashMap<String, Int>()

    @Volatile
    private var onConnectedListener: (() -> Unit)? = null

    /** Optional hook for JVM unit tests (bypasses native JNI library). */
    @Volatile
    internal var testForwarderOverride: ((host: String, port: Int) -> Int)? = null

    @Volatile
    internal var testConnectedOverride: Boolean? = null

    val isConnected: Boolean
        get() = testConnectedOverride ?: _status.value.isConnected

    fun setOnConnectedListener(listener: (() -> Unit)?) {
        onConnectedListener = listener
    }

    fun shouldUseTunnel(
        settings: AppSettings?,
        isAwayFromHome: Boolean
    ): Boolean {
        if (!isConnected) return false
        val mode = settings?.remoteAccessMode ?: RemoteAccessMode.AUTO
        return when (mode) {
            RemoteAccessMode.LAN_ONLY -> false
            RemoteAccessMode.REMOTE_ONLY -> true
            RemoteAccessMode.AUTO -> isAwayFromHome
        }
    }

    /**
     * Resolves a target LAN camera endpoint (e.g. 192.168.1.9:554) into a local
     * loopback endpoint (127.0.0.1:<localPort>) tunneled over embedded Tailscale
     * whenever remote tunneling is active.
     */
    fun resolveEndpoint(
        host: String,
        port: Int,
        settings: AppSettings?,
        isAwayFromHome: Boolean
    ): Pair<String, Int> {
        val cleanHost = host.trim()
        val safePort = port.coerceIn(1, 65535)
        if (cleanHost.isBlank() || cleanHost == "127.0.0.1" || cleanHost.equals("localhost", ignoreCase = true)) {
            return cleanHost to safePort
        }
        if (!shouldUseTunnel(settings, isAwayFromHome)) {
            return cleanHost to safePort
        }

        val key = "$cleanHost:$safePort"
        localPortCache[key]?.let { cached ->
            if (cached in 1..65535) return "127.0.0.1" to cached
        }

        val override = testForwarderOverride
        if (override != null) {
            val mapped = override(cleanHost, safePort)
            if (mapped in 1..65535) {
                localPortCache[key] = mapped
                return "127.0.0.1" to mapped
            }
            return cleanHost to safePort
        }

        return try {
            val localPort = Tsnetbridge.ensureForwarder(cleanHost, safePort)
            if (localPort in 1..65535) {
                localPortCache[key] = localPort
                AppLogger.i("TAILSCALE", "Mở đường hầm cục bộ 127.0.0.1:$localPort -> $key")
                "127.0.0.1" to localPort
            } else {
                cleanHost to safePort
            }
        } catch (e: Throwable) {
            AppLogger.e("TAILSCALE", "Không tạo được forwarder tới $key: ${e.localizedMessage}")
            cleanHost to safePort
        }
    }

    fun start(
        context: Context,
        hostname: String,
        authKey: String = "",
        forceRestart: Boolean = false
    ) {
        val cur = _status.value.state
        if (!forceRestart && (
                cur == EmbeddedTailscaleState.STARTING ||
                    cur == EmbeddedTailscaleState.NEEDS_LOGIN ||
                    cur == EmbeddedTailscaleState.CONNECTED
                )
        ) {
            refreshDns(context)
            return
        }

        val stateDir = File(context.applicationContext.filesDir, "tsnet_state").absolutePath
        val dnsCsv = extractActiveDnsCsv(context)
        val safeHost = hostname.trim().ifBlank { "camlan-android" }
            .lowercase()
            .replace(Regex("[^a-z0-9-]"), "-")
            .trim('-')
            .ifBlank { "camlan-android" }

        localPortCache.clear()
        _status.value = _status.value.copy(
            state = EmbeddedTailscaleState.STARTING,
            message = "Đang khởi động Tailscale tích hợp...",
            authUrl = ""
        )

        scope.launch {
            try {
                // Push Android network interfaces + gateway + DNS BEFORE starting tsnet
                // so netmon never touches netlinkrib (blocked by SELinux on Android 11-16).
                pushAndroidNetworkSnapshot(context)
                AppLogger.i("TAILSCALE", "Khởi động Tailscale tích hợp (hostname=$safeHost, dns=$dnsCsv)")
                Tsnetbridge.start(stateDir, safeHost, authKey.trim(), dnsCsv, object : StatusCallback {
                    override fun onStateChanged(state: String?, selfIp: String?, message: String?) {
                        val mapped = when (state?.uppercase()) {
                            "CONNECTED" -> EmbeddedTailscaleState.CONNECTED
                            "STARTING" -> EmbeddedTailscaleState.STARTING
                            "NEEDS_LOGIN" -> EmbeddedTailscaleState.NEEDS_LOGIN
                            "ERROR" -> EmbeddedTailscaleState.ERROR
                            else -> EmbeddedTailscaleState.STOPPED
                        }
                        val wasConnected = _status.value.isConnected
                        val prevAuthUrl = _status.value.authUrl
                        _status.value = _status.value.copy(
                            state = mapped,
                            selfIp = selfIp.orEmpty().ifBlank { if (mapped == EmbeddedTailscaleState.CONNECTED) _status.value.selfIp else "" },
                            authUrl = if (mapped == EmbeddedTailscaleState.CONNECTED || mapped == EmbeddedTailscaleState.STOPPED) "" else prevAuthUrl,
                            message = message.orEmpty().ifBlank { _status.value.message }
                        )
                        AppLogger.i("TAILSCALE", "Trạng thái=$mapped | IP=${selfIp.orEmpty()} | ${message.orEmpty()}")
                        if (!wasConnected && mapped == EmbeddedTailscaleState.CONNECTED) {
                            onConnectedListener?.invoke()
                            scope.launch { refreshPeersSummaryInternal() }
                        }
                    }

                    override fun onAuthURL(url: String?) {
                        val cleanUrl = url.orEmpty().trim()
                        if (cleanUrl.isNotBlank()) {
                            AppLogger.i("TAILSCALE", "Nhận link đăng nhập Tailscale (sẵn sàng mở trình duyệt)")
                            _status.value = _status.value.copy(
                                state = EmbeddedTailscaleState.NEEDS_LOGIN,
                                authUrl = cleanUrl,
                                message = "Sẵn sàng đăng nhập tài khoản Tailscale"
                            )
                        }
                    }

                    override fun onLog(line: String?) {
                        val msg = line.orEmpty().trim()
                        if (msg.isNotBlank()) {
                            AppLogger.i("TAILSCALE", msg.take(220))
                        }
                    }
                })
            } catch (e: Throwable) {
                val err = "Không thể khởi động Tailscale tích hợp: ${e.localizedMessage ?: e.javaClass.simpleName}"
                AppLogger.e("TAILSCALE", err)
                _status.value = _status.value.copy(
                    state = EmbeddedTailscaleState.ERROR,
                    message = err
                )
            }
        }
    }

    fun stop() {
        localPortCache.clear()
        scope.launch {
            runCatching { Tsnetbridge.stop() }
            _status.value = TailscaleStatus(
                state = EmbeddedTailscaleState.STOPPED,
                message = "Tailscale tích hợp đang tắt"
            )
            AppLogger.i("TAILSCALE", "Đã tắt Tailscale tích hợp")
        }
    }

    suspend fun logout(context: Context): Result<Unit> = withContext(Dispatchers.IO) {
        localPortCache.clear()
        val stateDir = File(context.applicationContext.filesDir, "tsnet_state").absolutePath
        runCatching {
            Tsnetbridge.logout(stateDir)
            _status.value = TailscaleStatus(
                state = EmbeddedTailscaleState.STOPPED,
                message = "Đã đăng xuất tài khoản Tailscale"
            )
            AppLogger.i("TAILSCALE", "Đã đăng xuất và xóa phiên Tailscale tích hợp")
        }
    }

    suspend fun requestLogin(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            Tsnetbridge.requestLogin()
        }
    }

    fun refreshDns(context: Context) {
        scope.launch {
            runCatching { pushAndroidNetworkSnapshot(context) }
        }
    }

    private fun pushAndroidNetworkSnapshot(context: Context) {
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val lp = runCatching { cm?.getLinkProperties(cm.activeNetwork) }.getOrNull()
        val defaultIfName = lp?.interfaceName.orEmpty()
        val defaultGw = lp?.routes
            ?.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }
            ?.gateway?.hostAddress
            ?: lp?.routes?.firstOrNull { it.isDefaultRoute }?.gateway?.hostAddress
            ?: ""
        val dnsCsv = extractActiveDnsCsv(context)

        val lines = mutableListOf<String>()
        val seenNames = mutableSetOf<String>()

        // 1. Always include active Android LinkProperties interface first (works even when getNetworkInterfaces restricts non-active IFs)
        if (lp != null && defaultIfName.isNotBlank()) {
            val cidrs = lp.linkAddresses.mapNotNull { la ->
                val ip = la.address?.hostAddress?.substringBefore('%') ?: return@mapNotNull null
                "$ip/${la.prefixLength}"
            }
            if (cidrs.isNotEmpty()) {
                val mtu = runCatching { lp.mtu }.getOrDefault(1500).let { if (it > 0) it else 1500 }
                lines += "$defaultIfName|2|$mtu|1|0|${cidrs.joinToString(",")}"
                seenNames += defaultIfName
            }
        }

        // 2. Enumerate Java NetworkInterfaces (uses Bionic getifaddrs, permitted on Android 11-16)
        runCatching {
            val nis = NetworkInterface.getNetworkInterfaces()
            while (nis != null && nis.hasMoreElements()) {
                val ni = nis.nextElement()
                val name = ni.name ?: continue
                if (seenNames.contains(name)) continue
                val isUp = runCatching { ni.isUp }.getOrDefault(false)
                val isLoopback = runCatching { ni.isLoopback }.getOrDefault(false)
                val idx = runCatching { ni.index }.getOrDefault(lines.size + 1).coerceAtLeast(1)
                val mtu = runCatching { ni.mtu }.getOrDefault(1500).let { if (it > 0) it else 1500 }
                val cidrs = ni.interfaceAddresses.mapNotNull { ia ->
                    val ip = ia.address?.hostAddress?.substringBefore('%') ?: return@mapNotNull null
                    val prefix = ia.networkPrefixLength.toInt().coerceIn(0, if (ip.contains(":")) 128 else 32)
                    "$ip/$prefix"
                }
                if (cidrs.isNotEmpty() && isUp) {
                    lines += "$name|$idx|$mtu|1|${if (isLoopback) 1 else 0}|${cidrs.joinToString(",")}"
                    seenNames += name
                }
            }
        }

        if (!seenNames.contains("lo")) {
            lines += "lo|1|65536|1|1|127.0.0.1/8"
        }

        Tsnetbridge.updateAndroidNetwork(lines.joinToString("\n"), defaultIfName, defaultGw, dnsCsv)
    }

    suspend fun refreshPeersSummary(): String = withContext(Dispatchers.IO) {
        refreshPeersSummaryInternal()
    }

    private fun refreshPeersSummaryInternal(): String {
        val summary = runCatching { Tsnetbridge.getPeersSummary() }
            .getOrElse { "Không đọc được danh sách thiết bị: ${it.localizedMessage}" }
        _status.value = _status.value.copy(peersSummary = summary)
        return summary
    }

    suspend fun probeTarget(host: String, port: Int, timeoutMs: Int = 6000): String = withContext(Dispatchers.IO) {
        val raw = runCatching { Tsnetbridge.probeTarget(host.trim(), port, timeoutMs) }
            .getOrElse { "ERR|${it.localizedMessage}" }
        val formatted = if (raw.startsWith("OK|")) {
            val latency = raw.removePrefix("OK|")
            "Kết nối OK tới $host:$port qua Tailscale ($latency)"
        } else {
            val detail = raw.removePrefix("ERR|")
            "Không tới được $host:$port qua Tailscale ($detail). Hãy kiểm tra thiết bị ở nhà đã bật Tailscale Subnet Router 192.168.1.0/24 và duyệt trên Tailscale Admin chưa."
        }
        AppLogger.i("TAILSCALE", "Probe $host:$port -> $formatted")
        _status.value = _status.value.copy(lastProbeResult = formatted)
        formatted
    }

    fun clearTestOverrides() {
        localPortCache.clear()
        testForwarderOverride = null
        testConnectedOverride = null
    }

    private fun extractActiveDnsCsv(context: Context): String {
        return try {
            val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val lp = cm?.getLinkProperties(cm.activeNetwork)
            lp?.dnsServers
                ?.mapNotNull { it.hostAddress }
                ?.filter { !it.contains(":") } // Prefer IPv4 DNS servers first
                ?.joinToString(",")
                .orEmpty()
        } catch (_: Exception) {
            ""
        }
    }
}
