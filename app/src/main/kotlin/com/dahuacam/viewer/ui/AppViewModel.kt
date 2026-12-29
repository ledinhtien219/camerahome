package com.dahuacam.viewer.ui

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.dahuacam.viewer.BuildConfig
import com.dahuacam.viewer.data.ConfigRepository
import com.dahuacam.viewer.logging.AppLogger
import com.dahuacam.viewer.model.AppSettings
import com.dahuacam.viewer.model.AppThemeMode
import com.dahuacam.viewer.model.CameraBrand
import com.dahuacam.viewer.model.CameraChannel
import com.dahuacam.viewer.model.CameraLimits
import com.dahuacam.viewer.model.DiscoveredDevice
import com.dahuacam.viewer.model.EmbeddedTailscaleState
import com.dahuacam.viewer.model.GridLayoutMode
import com.dahuacam.viewer.model.RemoteAccessMode
import com.dahuacam.viewer.model.RtspTestResult
import com.dahuacam.viewer.model.TailscaleStatus
import com.dahuacam.viewer.model.UpdateReleaseInfo
import com.dahuacam.viewer.model.UpdateUiState
import com.dahuacam.viewer.network.AppUpdaterClient
import com.dahuacam.viewer.network.DirectCameraClient
import com.dahuacam.viewer.network.LanScanner
import com.dahuacam.viewer.network.TailscaleTunnelManager
import com.dahuacam.viewer.network.TalkbackState
import com.dahuacam.viewer.network.TwoWayAudioManager
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
    val tailscaleStatus: StateFlow<TailscaleStatus> = TailscaleTunnelManager.status

    private val _isProbingTailscale = MutableStateFlow(false)
    val isProbingTailscale: StateFlow<Boolean> = _isProbingTailscale.asStateFlow()

    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private val _isOnCellularOrAway = MutableStateFlow(false)
    val isOnCellularOrAway: StateFlow<Boolean> = _isOnCellularOrAway.asStateFlow()

    private val _isSameSubnetAway = MutableStateFlow(false)
    val isSameSubnetAway: StateFlow<Boolean> = _isSameSubnetAway.asStateFlow()

    private var networkProbeJob: Job? = null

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
        TailscaleTunnelManager.refreshDns(getApplication())

        networkProbeJob?.cancel()
        networkProbeJob = viewModelScope.launch {
            val curSettings = _settings.value
            val cm = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
            val hasWifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            val hasCellular = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
            val isCellularOnly = hasCellular && !hasWifi
            val homeSubnet = curSettings.homeSubnetPrefix.trim()
            val subnetMatchesHome = detected != null && (
                homeSubnet.isBlank() ||
                    detected.subnetPrefix.isBlank() ||
                    detected.subnetPrefix == homeSubnet
                )

            val realCameras = if (curSettings.demoMode) {
                emptyList()
            } else {
                _cameras.value.filter {
                    it.enabled &&
                        it.password.isNotBlank() &&
                        it.ip.trim().count { c -> c == '.' } == 3 &&
                        !it.ip.contains("xxx", ignoreCase = true)
                }
            }

            // If phone is on Wi-Fi sharing the same 192.168.1.x subnet, verify within 850ms
            // whether any real home camera is reachable on LAN (catches office/cafe 192.168.1.x Wi-Fi!)
            val homeLanReachable = if (
                detected?.hasVpnTunnel != true &&
                !isCellularOnly &&
                detected != null &&
                subnetMatchesHome &&
                realCameras.isNotEmpty()
            ) {
                LanScanner.isHomeCameraLanReachable(realCameras, timeoutMs = 850)
            } else {
                true
            }

            val (away, sameSubnetAway) = LanScanner.evaluateAwayStatus(
                subnetMatchesHome = subnetMatchesHome,
                hasExternalVpn = detected?.hasVpnTunnel == true,
                isCellularOnly = isCellularOnly,
                hasLanInfo = detected != null,
                hasConfiguredCameras = realCameras.isNotEmpty(),
                homeCameraLanReachable = homeLanReachable
            )

            val prevAway = _isOnCellularOrAway.value
            val prevSameSubnetAway = _isSameSubnetAway.value
            _isOnCellularOrAway.value = away
            _isSameSubnetAway.value = sameSubnetAway

            if (sameSubnetAway && !prevSameSubnetAway) {
                AppLogger.i(
                    "NETWORK",
                    "Phát hiện Wi-Fi nơi khác trùng dải ${detected?.subnetPrefix ?: homeSubnet}.x (không thấy camera LAN) -> tự chuyển sang chế độ Từ xa!"
                )
            }

            if (curSettings.embeddedTailscaleEnabled &&
                (away || !curSettings.embeddedTailscaleAutoAway) &&
                !TailscaleTunnelManager.isConnected
            ) {
                TailscaleTunnelManager.start(
                    context = getApplication(),
                    hostname = curSettings.embeddedTailscaleHostname,
                    authKey = curSettings.embeddedTailscaleAuthKey
                )
            }

            if (prevAway != away || prevSameSubnetAway != sameSubnetAway) {
                _streamRefreshNonce.value += 1
            }
        }
    }

    fun onQuickTailscaleModeToggle() {
        val current = _settings.value
        val ts = tailscaleStatus.value
        if (!ts.isConnected) {
            if (ts.state == EmbeddedTailscaleState.STOPPED || ts.state == EmbeddedTailscaleState.ERROR) {
                setEmbeddedTailscaleEnabled(true)
            } else {
                _snackbarMessage.value = ts.message
            }
            return
        }
        val usingNow = TailscaleTunnelManager.shouldUseTunnel(current, _isOnCellularOrAway.value)
        if (!usingNow) {
            updateSettings(current.copy(remoteAccessMode = RemoteAccessMode.REMOTE_ONLY))
            _snackbarMessage.value = "Đã chuyển sang chạy qua Tailscale tích hợp (Từ xa)."
        } else if (current.remoteAccessMode == RemoteAccessMode.REMOTE_ONLY) {
            updateSettings(current.copy(remoteAccessMode = RemoteAccessMode.AUTO))
            _snackbarMessage.value = "Đã chuyển về Tự động (LAN khi ở nhà / Tailscale khi ra ngoài)."
        } else {
            // Currently AUTO + away + connected -> keep connected, just inform
            _snackbarMessage.value = "Đang xem qua Tailscale tích hợp (${ts.selfIp.ifBlank { "OK" }})."
        }
    }

    init {
        TailscaleTunnelManager.setOnConnectedListener {
            _streamRefreshNonce.value += 1
        }
        registerNetworkMonitor()
        refreshLocalNetworkInfo()
    }

    private fun registerNetworkMonitor() {
        val cm = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                viewModelScope.launch { refreshLocalNetworkInfo() }
            }

            override fun onLost(network: Network) {
                viewModelScope.launch { refreshLocalNetworkInfo() }
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                viewModelScope.launch { refreshLocalNetworkInfo() }
            }
        }
        runCatching {
            cm.registerDefaultNetworkCallback(cb)
            networkCallback = cb
        }
    }

    override fun onCleared() {
        TailscaleTunnelManager.setOnConnectedListener(null)
        networkCallback?.let { cb ->
            val cm = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            runCatching { cm?.unregisterNetworkCallback(cb) }
        }
        networkCallback = null
        twoWayAudio.stopTalk()
        super.onCleared()
    }

    fun setEmbeddedTailscaleEnabled(enabled: Boolean) {
        val updated = _settings.value.copy(embeddedTailscaleEnabled = enabled)
        _settings.value = updated
        repo.saveSettings(updated)
        if (enabled) {
            TailscaleTunnelManager.start(
                context = getApplication(),
                hostname = updated.embeddedTailscaleHostname,
                authKey = updated.embeddedTailscaleAuthKey
            )
            _snackbarMessage.value = "Đang bật Tailscale tích hợp trong app..."
        } else {
            TailscaleTunnelManager.stop()
            _streamRefreshNonce.value += 1
            _snackbarMessage.value = "Đã tắt Tailscale tích hợp."
        }
    }

    fun startEmbeddedTailscaleNow(authKeyOverride: String? = null) {
        val current = _settings.value
        val key = (authKeyOverride ?: current.embeddedTailscaleAuthKey).trim()
        val updated = current.copy(
            embeddedTailscaleEnabled = true,
            embeddedTailscaleAuthKey = key
        )
        _settings.value = updated
        repo.saveSettings(updated)
        TailscaleTunnelManager.start(
            context = getApplication(),
            hostname = updated.embeddedTailscaleHostname,
            authKey = key,
            forceRestart = true
        )
    }

    fun requestTailscaleInteractiveLogin() {
        viewModelScope.launch {
            val current = _settings.value
            if (!current.embeddedTailscaleEnabled) {
                val updated = current.copy(embeddedTailscaleEnabled = true)
                _settings.value = updated
                repo.saveSettings(updated)
            }
            if (tailscaleStatus.value.state == com.dahuacam.viewer.model.EmbeddedTailscaleState.STOPPED ||
                tailscaleStatus.value.state == com.dahuacam.viewer.model.EmbeddedTailscaleState.ERROR
            ) {
                TailscaleTunnelManager.start(
                    context = getApplication(),
                    hostname = _settings.value.embeddedTailscaleHostname,
                    authKey = _settings.value.embeddedTailscaleAuthKey
                )
            } else {
                TailscaleTunnelManager.requestLogin()
            }
        }
    }

    fun logoutEmbeddedTailscale() {
        viewModelScope.launch {
            val updated = _settings.value.copy(
                embeddedTailscaleEnabled = false,
                embeddedTailscaleAuthKey = ""
            )
            _settings.value = updated
            repo.saveSettings(updated)
            TailscaleTunnelManager.logout(getApplication())
            _streamRefreshNonce.value += 1
            _snackbarMessage.value = "Đã đăng xuất tài khoản Tailscale tích hợp."
        }
    }

    fun probeTailscaleHome() {
        if (_isProbingTailscale.value) return
        viewModelScope.launch {
            _isProbingTailscale.value = true
            try {
                TailscaleTunnelManager.refreshPeersSummary()
                val firstCam = _cameras.value.firstOrNull { it.enabled && it.ip.isNotBlank() }
                if (firstCam != null) {
                    val msg = TailscaleTunnelManager.probeTarget(firstCam.ip, firstCam.rtspPort)
                    _snackbarMessage.value = msg
                } else {
                    _snackbarMessage.value = "Đã làm mới danh sách thiết bị Tailscale."
                }
            } finally {
                _isProbingTailscale.value = false
            }
        }
    }

    fun startTalkback(camera: CameraChannel) {
        twoWayAudio.startTalk(
            camera = camera,
            demoMode = _settings.value.demoMode,
            settings = _settings.value,
            isAwayFromHome = _isOnCellularOrAway.value
        )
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
            val res = cameraClient.testAndResolveRtsp(
                camera = camera,
                settings = _settings.value,
                isAwayFromHome = _isOnCellularOrAway.value
            )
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
            val res = cameraClient.sendDirectPtz(
                camera = camera,
                direction = code,
                start = start,
                settings = _settings.value,
                isAwayFromHome = _isOnCellularOrAway.value
            )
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
