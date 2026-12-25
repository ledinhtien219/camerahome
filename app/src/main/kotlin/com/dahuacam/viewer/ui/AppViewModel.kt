package com.dahuacam.viewer.ui

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.dahuacam.viewer.BuildConfig
import com.dahuacam.viewer.data.ConfigRepository
import com.dahuacam.viewer.model.AppSettings
import com.dahuacam.viewer.model.AppThemeMode
import com.dahuacam.viewer.model.CameraBrand
import com.dahuacam.viewer.model.CameraChannel
import com.dahuacam.viewer.model.CameraLimits
import com.dahuacam.viewer.model.DiscoveredDevice
import com.dahuacam.viewer.model.GridLayoutMode
import com.dahuacam.viewer.model.RtspTestResult
import com.dahuacam.viewer.model.UpdateReleaseInfo
import com.dahuacam.viewer.model.UpdateUiState
import com.dahuacam.viewer.network.AppUpdaterClient
import com.dahuacam.viewer.network.DirectCameraClient
import com.dahuacam.viewer.network.LanScanner
import com.dahuacam.viewer.network.TalkbackState
import com.dahuacam.viewer.network.TwoWayAudioManager
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AppViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = ConfigRepository(application.applicationContext)
    private val cameraClient = DirectCameraClient()
    private val updaterClient = AppUpdaterClient()
    private val twoWayAudio = TwoWayAudioManager()

    val talkbackState: StateFlow<TalkbackState> = twoWayAudio.state
    val micLevel: StateFlow<Float> = twoWayAudio.micLevel

    private val _isOnCellularOrAway = MutableStateFlow(false)
    val isOnCellularOrAway: StateFlow<Boolean> = _isOnCellularOrAway.asStateFlow()

    private val _updateState = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val updateState: StateFlow<UpdateUiState> = _updateState.asStateFlow()

    private val _showUpdateDialog = MutableStateFlow(false)
    val showUpdateDialog: StateFlow<Boolean> = _showUpdateDialog.asStateFlow()

    private val _settings = MutableStateFlow(repo.loadSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _cameras = MutableStateFlow(repo.loadCameras().take(CameraLimits.MAX_CAMERAS))
    val cameras: StateFlow<List<CameraChannel>> = _cameras.asStateFlow()

    private val _localNetInfo = MutableStateFlow(LanScanner.detectLocalNetwork())
    val localNetInfo: StateFlow<LanScanner.LocalNetworkInfo?> = _localNetInfo.asStateFlow()

    private val _isScanningLan = MutableStateFlow(false)
    val isScanningLan: StateFlow<Boolean> = _isScanningLan.asStateFlow()

    private val _scanProgress = MutableStateFlow(0f)
    val scanProgress: StateFlow<Float> = _scanProgress.asStateFlow()

    private val _scanPhaseLabel = MutableStateFlow("")
    val scanPhaseLabel: StateFlow<String> = _scanPhaseLabel.asStateFlow()

    private val _discoveredDevices = MutableStateFlow<List<DiscoveredDevice>>(emptyList())
    val discoveredDevices: StateFlow<List<DiscoveredDevice>> = _discoveredDevices.asStateFlow()

    private val _isTestingCamera = MutableStateFlow(false)
    val isTestingCamera: StateFlow<Boolean> = _isTestingCamera.asStateFlow()

    private val _rtspTestResult = MutableStateFlow<RtspTestResult?>(null)
    val rtspTestResult: StateFlow<RtspTestResult?> = _rtspTestResult.asStateFlow()

    private val _streamRefreshNonce = MutableStateFlow(0)
    val streamRefreshNonce: StateFlow<Int> = _streamRefreshNonce.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    fun consumeSnackbar() {
        _snackbarMessage.value = null
    }

    fun clearRtspTestResult() {
        _rtspTestResult.value = null
    }

    fun showMessage(msg: String) {
        _snackbarMessage.value = msg
    }

    fun refreshLocalNetworkInfo() {
        val detected = LanScanner.detectLocalNetwork()
        _localNetInfo.value = detected
        _isOnCellularOrAway.value = computeIsAwayFromHome(detected, _settings.value.homeSubnetPrefix)
    }

    private fun computeIsAwayFromHome(
        net: LanScanner.LocalNetworkInfo?,
        homeSubnet: String
    ): Boolean {
        if (net?.hasVpnTunnel == true) return false
        val cm = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
        val hasWifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        val hasCellular = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
        if (hasCellular && !hasWifi) return true
        if (net == null) return true
        if (homeSubnet.isNotBlank() && net.subnetPrefix.isNotBlank() && net.subnetPrefix != homeSubnet) {
            return true
        }
        return false
    }

    init {
        refreshLocalNetworkInfo()
    }

    override fun onCleared() {
        twoWayAudio.stopTalk()
        super.onCleared()
    }

    fun startTalkback(camera: CameraChannel) {
        twoWayAudio.startTalk(camera, _settings.value.demoMode)
    }

    fun stopTalkback() {
        twoWayAudio.stopTalk()
    }

    fun clearTalkbackError() {
        twoWayAudio.clearError()
    }

    fun refreshStreams() {
        refreshLocalNetworkInfo()
        _streamRefreshNonce.value += 1
    }

    fun updateSettings(newSettings: AppSettings) {
        _settings.value = newSettings
        repo.saveSettings(newSettings)
        _streamRefreshNonce.value += 1
    }

    fun setGridLayoutMode(mode: GridLayoutMode) {
        val updated = _settings.value.copy(gridLayoutMode = mode)
        _settings.value = updated
        repo.saveSettings(updated)
    }

    fun setThemeMode(mode: AppThemeMode) {
        val updated = _settings.value.copy(themeMode = mode)
        _settings.value = updated
        repo.saveSettings(updated)
    }

    fun toggleQuickLightDark(currentlyDark: Boolean) {
        val next = if (currentlyDark) AppThemeMode.LIGHT else AppThemeMode.DARK
        setThemeMode(next)
    }

    fun startWifiLanScan(customSubnetOverride: String = "") {
        if (_isScanningLan.value) return
        viewModelScope.launch {
            val detected = LanScanner.detectLocalNetwork()
            _localNetInfo.value = detected
            val subnet = customSubnetOverride.trim().ifBlank { detected?.subnetPrefix.orEmpty() }
            if (subnet.isBlank()) {
                _snackbarMessage.value = "Chưa kết nối Wi-Fi nội bộ. Hãy bật Wi-Fi cùng mạng với camera."
                return@launch
            }

            _isScanningLan.value = true
            _scanProgress.value = 0.05f
            _scanPhaseLabel.value = "Đang khởi tạo quét trên $subnet.x..."
            _discoveredDevices.value = emptyList()

            val found = LanScanner.scanWifiAndLan(
                context = getApplication(),
                subnetPrefix = subnet,
                onProgress = { label, pct ->
                    _scanPhaseLabel.value = label
                    _scanProgress.value = pct
                },
                onDeviceFound = { dev ->
                    val current = _discoveredDevices.value.filterNot { it.ip == dev.ip } + dev
                    _discoveredDevices.value = current.sortedBy {
                        it.ip.substringAfterLast(".").toIntOrNull() ?: 0
                    }
                }
            )

            _isScanningLan.value = false
            _scanProgress.value = 1f
            _scanPhaseLabel.value = if (found.isEmpty()) {
                "Không tìm thấy camera nào trên dải $subnet.x"
            } else {
                "Hoàn tất! Tìm thấy ${found.size} thiết bị camera trên Wi-Fi/LAN."
            }
        }
    }

    fun testCameraRtsp(camera: CameraChannel, onResolved: ((CameraChannel) -> Unit)? = null) {
        viewModelScope.launch {
            _isTestingCamera.value = true
            _rtspTestResult.value = null
            val res = cameraClient.testAndResolveRtsp(camera)
            _rtspTestResult.value = res
            _isTestingCamera.value = false
            if (res.success) {
                val resolved = camera.copy(
                    mainRtspPath = res.resolvedMainPath.ifBlank { camera.mainRtspPath },
                    subRtspPath = res.resolvedSubPath.ifBlank { camera.subRtspPath }
                )
                onResolved?.invoke(resolved)
            }
        }
    }

    fun upsertCamera(camera: CameraChannel, disableDemoOnSave: Boolean = true): Boolean {
        val current = _cameras.value
        val exists = current.any { it.id == camera.id }
        if (!exists && current.size >= CameraLimits.MAX_CAMERAS) {
            _snackbarMessage.value = "Đã đạt tối đa ${CameraLimits.MAX_CAMERAS} camera. Hãy xóa hoặc sửa bớt camera cũ."
            return false
        }
        val updatedList = if (exists) {
            current.map { if (it.id == camera.id) camera else it }
        } else {
            val nextId = (current.maxOfOrNull { it.id } ?: 0) + 1
            current + camera.copy(id = nextId)
        }
        _cameras.value = updatedList
        repo.saveCameras(updatedList)

        if (disableDemoOnSave && _settings.value.demoMode && camera.ip.isNotBlank() && camera.password.isNotBlank()) {
            val liveSettings = _settings.value.copy(demoMode = false)
            _settings.value = liveSettings
            repo.saveSettings(liveSettings)
        }
        _streamRefreshNonce.value += 1
        _snackbarMessage.value = "Đã lưu camera ${camera.name} (${updatedList.size}/${CameraLimits.MAX_CAMERAS})."
        return true
    }

    fun addOrUpdateFromDiscovery(
        device: DiscoveredDevice,
        name: String,
        brand: CameraBrand,
        username: String,
        password: String,
        resolvedMainPath: String = "",
        resolvedSubPath: String = ""
    ): Boolean {
        val current = _cameras.value
        val existingByIp = current.firstOrNull { it.ip.equals(device.ip, ignoreCase = true) }
        val mainPath = resolvedMainPath.ifBlank { brand.defaultMainPath }
        val subPath = resolvedSubPath.ifBlank { brand.defaultSubPath }

        val target = if (existingByIp != null) {
            existingByIp.copy(
                name = name.ifBlank { existingByIp.name },
                brand = brand,
                username = username.ifBlank { "admin" },
                password = password,
                mainRtspPath = mainPath,
                subRtspPath = subPath,
                modelInfo = device.modelName.ifBlank { existingByIp.modelInfo },
                enabled = true
            )
        } else {
            val placeholder = current.firstOrNull { it.brand == brand && it.password.isBlank() }
            if (placeholder != null) {
                placeholder.copy(
                    name = name.ifBlank { placeholder.name },
                    ip = device.ip,
                    username = username.ifBlank { "admin" },
                    password = password,
                    mainRtspPath = mainPath,
                    subRtspPath = subPath,
                    modelInfo = device.modelName,
                    enabled = true
                )
            } else {
                if (current.size >= CameraLimits.MAX_CAMERAS) {
                    _snackbarMessage.value = "Đã đạt giới hạn tối đa ${CameraLimits.MAX_CAMERAS} camera!"
                    return false
                }
                val nextId = (current.maxOfOrNull { it.id } ?: 0) + 1
                CameraChannel(
                    id = nextId,
                    name = name.ifBlank { "${brand.label} $nextId" },
                    brand = brand,
                    ip = device.ip,
                    username = username.ifBlank { "admin" },
                    password = password,
                    mainRtspPath = mainPath,
                    subRtspPath = subPath,
                    modelInfo = device.modelName,
                    ptzSupported = brand != CameraBrand.EZVIZ,
                    enabled = true
                )
            }
        }
        return upsertCamera(target, disableDemoOnSave = true)
    }

    fun fillUpTo16DemoSlots() {
        val current = _cameras.value.toMutableList()
        var nextId = (current.maxOfOrNull { it.id } ?: 0) + 1
        while (current.size < CameraLimits.MAX_CAMERAS) {
            val slot = current.size + 1
            val brand = if (slot % 2 == 1) CameraBrand.IMOU else CameraBrand.EZVIZ
            current += CameraChannel(
                id = nextId++,
                name = "${brand.label} $slot - Kênh $slot",
                brand = brand,
                ip = "192.168.1.${110 + slot}",
                ptzSupported = brand == CameraBrand.IMOU,
                enabled = true
            )
        }
        _cameras.value = current
        repo.saveCameras(current)
        _streamRefreshNonce.value += 1
        _snackbarMessage.value = "Đã mở đủ ${CameraLimits.MAX_CAMERAS} kênh camera (bạn có thể chọn lưới 2×2, 3×3 hoặc 4×4)."
    }

    fun removeCamera(id: Int) {
        if (_cameras.value.size <= 1) {
            _snackbarMessage.value = "Cần giữ lại ít nhất 1 camera."
            return
        }
        val updated = _cameras.value.filterNot { it.id == id }
        _cameras.value = updated
        repo.saveCameras(updated)
        _snackbarMessage.value = "Đã xóa camera (${updated.size}/${CameraLimits.MAX_CAMERAS})."
    }

    fun resetToDefaultCameras() {
        val defaults = repo.defaultCameras()
        _cameras.value = defaults
        repo.saveCameras(defaults)
        val demoSettings = _settings.value.copy(demoMode = true, gridLayoutMode = GridLayoutMode.GRID_2X2)
        _settings.value = demoSettings
        repo.saveSettings(demoSettings)
        _streamRefreshNonce.value += 1
        _snackbarMessage.value = "Đã khôi phục 4 camera mẫu (tối đa ${CameraLimits.MAX_CAMERAS} camera)."
    }

    fun saveCapturedFrame(bitmap: Bitmap?, camera: CameraChannel) {
        if (_settings.value.demoMode) {
            _snackbarMessage.value = "Đang ở chế độ Demo: Ảnh chụp sẽ lưu vào Pictures/CamLANViewer khi xem camera thật."
            return
        }
        if (bitmap == null) {
            _snackbarMessage.value = "Chưa có khung hình video sẵn sàng để chụp."
            return
        }
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                try {
                    repo.saveBitmapToGallery(bitmap, camera.name)
                } finally {
                    bitmap.recycle()
                }
            }
            _snackbarMessage.value = res.fold(
                onSuccess = { it },
                onFailure = { "Lỗi lưu ảnh: ${it.localizedMessage}" }
            )
        }
    }

    fun sendDirectPtz(camera: CameraChannel, code: String, start: Boolean) {
        if (_settings.value.demoMode) {
            if (start) _snackbarMessage.value = "Demo PTZ: $code (${camera.name})"
            return
        }
        viewModelScope.launch {
            val res = cameraClient.sendDirectPtz(camera, code, start)
            if (res.isFailure && start) {
                _snackbarMessage.value = res.exceptionOrNull()?.message ?: "Camera không hỗ trợ xoay PTZ qua LAN."
            }
        }
    }

    fun dismissUpdateDialog() {
        _showUpdateDialog.value = false
    }

    fun checkForUpdate(silent: Boolean = false, overrideUrl: String? = null) {
        val url = (overrideUrl ?: _settings.value.updateManifestUrl).trim()
        if (url.isBlank()) {
            if (!silent) {
                _updateState.value = UpdateUiState.Error("Hãy nhập link file version.json hoặc GitHub Releases để kiểm tra cập nhật.")
            }
            return
        }
        viewModelScope.launch {
            _updateState.value = UpdateUiState.Checking
            val result = updaterClient.checkForUpdate(
                manifestUrl = url,
                currentVersionCode = BuildConfig.VERSION_CODE,
                currentVersionName = BuildConfig.VERSION_NAME
            )
            result.fold(
                onSuccess = { release ->
                    if (release != null) {
                        _updateState.value = UpdateUiState.Available(release)
                        _showUpdateDialog.value = true
                    } else {
                        _updateState.value = UpdateUiState.UpToDate(BuildConfig.VERSION_NAME)
                        if (!silent) {
                            _snackbarMessage.value = "Bạn đang dùng phiên bản mới nhất (v${BuildConfig.VERSION_NAME})."
                        }
                    }
                },
                onFailure = { err ->
                    val msg = err.message ?: "Không kiểm tra được cập nhật."
                    _updateState.value = if (silent) UpdateUiState.Idle else UpdateUiState.Error(msg)
                }
            )
        }
    }

    fun downloadAndInstallUpdate(release: UpdateReleaseInfo) {
        viewModelScope.launch {
            _showUpdateDialog.value = true
            _updateState.value = UpdateUiState.Downloading(release, 0f, 0f, 0f)
            val result = updaterClient.downloadApk(
                context = getApplication(),
                release = release,
                onProgress = { pct, dlMb, totalMb ->
                    _updateState.value = UpdateUiState.Downloading(release, pct, dlMb, totalMb)
                }
            )
            result.fold(
                onSuccess = { apkFile ->
                    val canInstall = updaterClient.canInstallPackages(getApplication())
                    _updateState.value = UpdateUiState.ReadyToInstall(
                        release = release,
                        apkFilePath = apkFile.absolutePath,
                        needsInstallPermission = !canInstall
                    )
                    if (canInstall) {
                        installDownloadedApk(apkFile.absolutePath)
                    }
                },
                onFailure = { err ->
                    _updateState.value = UpdateUiState.Error(err.message ?: "Tải bản cập nhật thất bại.")
                }
            )
        }
    }

    fun openInstallPermissionSettings() {
        runCatching { updaterClient.openInstallUnknownAppsSettings(getApplication()) }
            .onFailure { _snackbarMessage.value = "Không mở được trang cấp quyền cài đặt." }
    }

    fun installDownloadedApk(filePath: String) {
        val file = File(filePath)
        if (!file.exists()) {
            _updateState.value = UpdateUiState.Error("File APK đã tải không tồn tại, hãy tải lại.")
            return
        }
        if (!updaterClient.canInstallPackages(getApplication())) {
            val current = _updateState.value
            if (current is UpdateUiState.ReadyToInstall) {
                _updateState.value = current.copy(needsInstallPermission = true)
            }
            openInstallPermissionSettings()
            _snackbarMessage.value = "Hãy bật 'Cho phép từ nguồn này' rồi quay lại bấm Cài đặt ngay."
            return
        }
        updaterClient.launchApkInstaller(getApplication(), file).onFailure { err ->
            _updateState.value = UpdateUiState.Error("Không mở được trình cài đặt Android: ${err.localizedMessage}")
        }
    }
}
