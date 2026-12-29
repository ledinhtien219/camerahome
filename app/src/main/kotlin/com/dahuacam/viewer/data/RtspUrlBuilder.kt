package com.dahuacam.viewer.data

import com.dahuacam.viewer.model.AppSettings
import com.dahuacam.viewer.model.CameraChannel
import com.dahuacam.viewer.model.RemoteAccessMode
import com.dahuacam.viewer.network.TailscaleTunnelManager
import java.net.URLEncoder

object RtspUrlBuilder {

    private fun encodeCred(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    fun buildLiveUrl(
        camera: CameraChannel,
        highQuality: Boolean,
        settings: AppSettings? = null,
        isAwayFromHome: Boolean = false
    ): String {
        // Priority 1: Embedded Tailscale userspace tunnel (zero external app / zero port-forwarding!)
        if (TailscaleTunnelManager.shouldUseTunnel(settings, isAwayFromHome)) {
            val (tunHost, tunPort) = TailscaleTunnelManager.resolveEndpoint(
                host = camera.ip,
                port = camera.rtspPort,
                settings = settings,
                isAwayFromHome = isAwayFromHome
            )
            if (tunHost == "127.0.0.1") {
                return buildUrlWithHostPort(camera, tunHost, tunPort, highQuality)
            }
        }

        // Priority 2: DDNS / Port-forwarding / Relay remote URL
        val useRemote = shouldUseRemote(settings, isAwayFromHome, camera)
        if (useRemote) {
            val remoteUrl = buildRemoteUrl(camera, settings?.remoteHost.orEmpty(), highQuality)
            if (remoteUrl != null) return remoteUrl
        }

        // Priority 3: Direct LAN RTSP URL
        return buildLanUrl(camera, highQuality)
    }

    private fun buildUrlWithHostPort(
        camera: CameraChannel,
        host: String,
        port: Int,
        highQuality: Boolean
    ): String {
        val custom = if (highQuality) camera.customMainRtsp.trim() else camera.customSubRtsp.trim()
        if (custom.startsWith("rtsp://", ignoreCase = true)) {
            val rewritten = Regex("""^(rtsp://(?:[^@/]+@)?)([^/:]+)(?::\d+)?(/.*)?$""", RegexOption.IGNORE_CASE)
                .replace(custom) { m ->
                    val prefix = m.groupValues[1]
                    val path = m.groupValues[3]
                    "$prefix$host:$port$path"
                }
            if (rewritten != custom) return rewritten
        }
        val auth = buildAuthPrefix(camera.username.trim(), camera.password)
        val rawPath = if (highQuality) {
            camera.mainRtspPath.trim().ifEmpty { camera.brand.defaultMainPath }
        } else {
            camera.subRtspPath.trim().ifEmpty { camera.brand.defaultSubPath }
        }
        val path = if (rawPath.startsWith("/")) rawPath else "/$rawPath"
        return "rtsp://$auth$host:$port$path"
    }

    fun buildLanUrl(
        camera: CameraChannel,
        highQuality: Boolean
    ): String {
        val custom = if (highQuality) camera.customMainRtsp.trim() else camera.customSubRtsp.trim()
        if (custom.isNotEmpty()) return custom

        val ip = camera.ip.trim().ifEmpty { "192.168.1.xxx" }
        val port = camera.rtspPort.coerceIn(1, 65535)
        val auth = buildAuthPrefix(camera.username.trim(), camera.password)
        val rawPath = if (highQuality) {
            camera.mainRtspPath.trim().ifEmpty { camera.brand.defaultMainPath }
        } else {
            camera.subRtspPath.trim().ifEmpty { camera.brand.defaultSubPath }
        }
        val path = if (rawPath.startsWith("/")) rawPath else "/$rawPath"
        return "rtsp://$auth$ip:$port$path"
    }

    fun buildRemoteUrl(
        camera: CameraChannel,
        globalRemoteHost: String,
        highQuality: Boolean
    ): String? {
        val explicitRemote = camera.remoteStreamUrl.trim()
        if (explicitRemote.isNotEmpty()) return explicitRemote

        val host = globalRemoteHost.trim()
            .removePrefix("rtsp://")
            .removePrefix("http://")
            .removePrefix("https://")
            .trimEnd('/')
        if (host.isBlank()) return null

        val port = if (camera.remoteRtspPort in 1..65535) camera.remoteRtspPort else camera.rtspPort.coerceIn(1, 65535)
        val auth = buildAuthPrefix(camera.username.trim(), camera.password)
        val rawPath = if (highQuality) {
            camera.mainRtspPath.trim().ifEmpty { camera.brand.defaultMainPath }
        } else {
            camera.subRtspPath.trim().ifEmpty { camera.brand.defaultSubPath }
        }
        val path = if (rawPath.startsWith("/")) rawPath else "/$rawPath"
        return "rtsp://$auth$host:$port$path"
    }

    fun hasRemoteConfigured(camera: CameraChannel, settings: AppSettings): Boolean {
        return camera.remoteStreamUrl.isNotBlank() || settings.remoteHost.isNotBlank()
    }

    fun shouldUseRemote(
        settings: AppSettings?,
        isAwayFromHome: Boolean,
        camera: CameraChannel
    ): Boolean {
        if (settings == null) return false
        if (!hasRemoteConfigured(camera, settings)) return false
        return when (settings.remoteAccessMode) {
            RemoteAccessMode.LAN_ONLY -> false
            RemoteAccessMode.REMOTE_ONLY -> true
            RemoteAccessMode.AUTO -> isAwayFromHome
        }
    }

    fun buildUrlForPath(
        ip: String,
        port: Int,
        username: String,
        password: String,
        path: String
    ): String {
        val auth = buildAuthPrefix(username.trim(), password)
        val cleanPath = if (path.startsWith("/")) path else "/$path"
        return "rtsp://$auth${ip.trim()}:${port.coerceIn(1, 65535)}$cleanPath"
    }

    fun redactUrl(url: String): String {
        return url.replace(Regex("(rtsp://[^:@/]+:)([^@/]+)(@)"), "$1****$3")
            .replace(Regex("(https?://[^:@/]+:)([^@/]+)(@)"), "$1****$3")
    }

    private fun buildAuthPrefix(username: String, password: String): String {
        if (username.isBlank()) return ""
        return if (password.isBlank()) {
            "${encodeCred(username)}@"
        } else {
            "${encodeCred(username)}:${encodeCred(password)}@"
        }
    }
}
