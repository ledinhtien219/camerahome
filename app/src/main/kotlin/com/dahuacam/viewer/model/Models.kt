package com.dahuacam.viewer.model

import kotlinx.serialization.Serializable

object CameraLimits {
    const val MAX_CAMERAS = 16
}

@Serializable
enum class GridLayoutMode(val label: String, val columns: Int, val pageSize: Int) {
    LIST_1X1("1×1", 1, 4),
    GRID_2X2("2×2", 2, 4),
    GRID_3X3("3×3", 3, 9),
    GRID_4X4("4×4", 4, 16)
}

@Serializable
enum class CameraBrand(
    val label: String,
    val defaultMainPath: String,
    val defaultSubPath: String,
    val passwordHint: String
) {
    IMOU(
        label = "Imou",
        defaultMainPath = "/cam/realmonitor?channel=1&subtype=0",
        defaultSubPath = "/cam/realmonitor?channel=1&subtype=1",
        passwordHint = "Safety Code (mã an toàn dưới đế cam)"
    ),
    EZVIZ(
        label = "Ezviz",
        defaultMainPath = "/h264_stream",
        defaultSubPath = "/h264/ch1/sub/av_stream",
        passwordHint = "Verification Code (6 ký tự trên tem cam)"
    ),
    ONVIF(
        label = "IP / ONVIF",
        defaultMainPath = "/stream1",
        defaultSubPath = "/stream2",
        passwordHint = "Mật khẩu camera"
    )
}

@Serializable
enum class AppThemeMode(val label: String) {
    DARK("Tối"),
    LIGHT("Sáng"),
    SYSTEM("Theo máy")
}

@Serializable
enum class RemoteAccessMode(val label: String) {
    AUTO("Tự động"),
    LAN_ONLY("Chỉ LAN"),
    REMOTE_ONLY("Từ xa")
}

enum class EmbeddedTailscaleState {
    STOPPED,
    STARTING,
    NEEDS_LOGIN,
    CONNECTED,
    ERROR
}

data class TailscaleStatus(
    val state: EmbeddedTailscaleState = EmbeddedTailscaleState.STOPPED,
    val selfIp: String = "",
    val authUrl: String = "",
    val message: String = "Tailscale tích hợp đang tắt",
    val peersSummary: String = "",
    val lastProbeResult: String = ""
) {
    val isConnected: Boolean
        get() = state == EmbeddedTailscaleState.CONNECTED
}

object UpdateDefaults {
    const val DEFAULT_MANIFEST_URL = "https://api.github.com/repos/ledinhtien219/camerahome/releases/latest"
}

@Serializable
data class AppSettings(
    val systemName: String = "Camera Wi-Fi / LAN",
    val useTcpTransport: Boolean = true,
    val autoReconnect: Boolean = true,
    val keepScreenOn: Boolean = true,
    val demoMode: Boolean = true,
    val gridLayoutMode: GridLayoutMode = GridLayoutMode.GRID_2X2,
    val autoCheckUpdate: Boolean = true,
    val updateManifestUrl: String = UpdateDefaults.DEFAULT_MANIFEST_URL,
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val remoteAccessMode: RemoteAccessMode = RemoteAccessMode.AUTO,
    val homeSubnetPrefix: String = "192.168.1",
    val remoteHost: String = "",
    val embeddedTailscaleEnabled: Boolean = false,
    val embeddedTailscaleAutoAway: Boolean = true,
    val embeddedTailscaleHostname: String = "camlan-android",
    val embeddedTailscaleAuthKey: String = ""
)

data class UpdateReleaseInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val changelog: String = "",
    val mandatory: Boolean = false
)

sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data class UpToDate(val currentVersion: String) : UpdateUiState
    data class Available(val release: UpdateReleaseInfo) : UpdateUiState
    data class Downloading(
        val release: UpdateReleaseInfo,
        val progress: Float,
        val downloadedMb: Float,
        val totalMb: Float
    ) : UpdateUiState
    data class ReadyToInstall(
        val release: UpdateReleaseInfo,
        val apkFilePath: String,
        val needsInstallPermission: Boolean = false
    ) : UpdateUiState
    data class Error(val message: String) : UpdateUiState
}

@Serializable
data class CameraChannel(
    val id: Int,
    val name: String,
    val brand: CameraBrand,
    val ip: String = "",
    val rtspPort: Int = 554,
    val httpPort: Int = 80,
    val username: String = "admin",
    val password: String = "",
    val mainRtspPath: String = brand.defaultMainPath,
    val subRtspPath: String = brand.defaultSubPath,
    val customMainRtsp: String = "",
    val customSubRtsp: String = "",
    val remoteRtspPort: Int = 0,
    val remoteStreamUrl: String = "",
    val modelInfo: String = "",
    val ptzSupported: Boolean = true,
    val enabled: Boolean = true
)

data class DiscoveredDevice(
    val ip: String,
    val openPorts: List<Int> = emptyList(),
    val modelName: String = "",
    val discoveryMethod: String = "LAN",
    val guessedType: String = "Camera IP",
    val suggestedBrand: CameraBrand = CameraBrand.ONVIF
)

data class RtspTestResult(
    val success: Boolean,
    val resolvedMainPath: String = "",
    val resolvedSubPath: String = "",
    val message: String = ""
)
