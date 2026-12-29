package com.dahuacam.viewer

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dahuacam.viewer.ui.AppViewModel
import com.dahuacam.viewer.ui.components.AutoUpdateDialog
import com.dahuacam.viewer.ui.screens.CamerasManageScreen
import com.dahuacam.viewer.ui.screens.LiveViewScreen
import com.dahuacam.viewer.ui.screens.ScannerScreen
import com.dahuacam.viewer.ui.screens.SettingsScreen
import com.dahuacam.viewer.ui.screens.SingleCameraScreen

private enum class MainTab(val label: String, val icon: ImageVector) {
    LIVE("Trực tiếp", Icons.Default.GridView),
    SCANNER("Quét LAN", Icons.Default.Radar),
    CAMERAS("Camera", Icons.Default.Videocam),
    SETTINGS("Cài đặt", Icons.Default.Settings)
}

@Composable
fun MainNavigation(
    vm: AppViewModel = viewModel(),
    isDarkTheme: Boolean = true
) {
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    var currentTab by remember { mutableStateOf(MainTab.LIVE) }
    var focusedCameraId by remember { mutableStateOf<Int?>(null) }

    val settings by vm.settings.collectAsState()
    val localNet by vm.localNetInfo.collectAsState()
    val isAwayFromHome by vm.isOnCellularOrAway.collectAsState()
    val isSameSubnetAway by vm.isSameSubnetAway.collectAsState()
    val cameras by vm.cameras.collectAsState()
    val isScanningLan by vm.isScanningLan.collectAsState()
    val scanProgress by vm.scanProgress.collectAsState()
    val scanPhaseLabel by vm.scanPhaseLabel.collectAsState()
    val discoveredDevices by vm.discoveredDevices.collectAsState()
    val isTestingCamera by vm.isTestingCamera.collectAsState()
    val rtspTestResult by vm.rtspTestResult.collectAsState()
    val streamRefreshNonce by vm.streamRefreshNonce.collectAsState()
    val snackbarMessage by vm.snackbarMessage.collectAsState()
    val updateState by vm.updateState.collectAsState()
    val showUpdateDialog by vm.showUpdateDialog.collectAsState()
    val talkbackState by vm.talkbackState.collectAsState()
    val micLevel by vm.micLevel.collectAsState()
    val tailscaleStatus by vm.tailscaleStatus.collectAsState()
    val isProbingTailscale by vm.isProbingTailscale.collectAsState()

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        vm.refreshLocalNetworkInfo()
        if (settings.autoCheckUpdate && settings.updateManifestUrl.isNotBlank()) {
            vm.checkForUpdate(silent = true)
        }
    }

    LaunchedEffect(snackbarMessage) {
        snackbarMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            vm.consumeSnackbar()
        }
    }

    if (showUpdateDialog) {
        AutoUpdateDialog(
            state = updateState,
            onStartDownload = vm::downloadAndInstallUpdate,
            onInstallApk = vm::installDownloadedApk,
            onOpenPermissionSettings = vm::openInstallPermissionSettings,
            onDismiss = vm::dismissUpdateDialog
        )
    }

    val focusedCamera = remember(focusedCameraId, cameras) {
        focusedCameraId?.let { id -> cameras.firstOrNull { it.id == id } }
    }

    // Full-screen single camera bypasses Scaffold chrome completely in landscape for true immersive display
    if (focusedCamera != null) {
        Box(modifier = Modifier.fillMaxSize()) {
            SingleCameraScreen(
                settings = settings,
                isAwayFromHome = isAwayFromHome,
                camera = focusedCamera,
                refreshNonce = streamRefreshNonce,
                talkbackState = talkbackState,
                micLevel = micLevel,
                onBack = {
                    vm.stopTalkback()
                    focusedCameraId = null
                },
                onCaptureFrame = { bmp -> vm.saveCapturedFrame(bmp, focusedCamera) },
                onPtzCommand = { code, start -> vm.sendDirectPtz(focusedCamera, code, start) },
                onStartTalk = { vm.startTalkback(focusedCamera) },
                onStopTalk = vm::stopTalkback,
                onClearTalkError = vm::clearTalkbackError,
                onShowMessage = vm::showMessage
            )
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(androidx.compose.ui.Alignment.BottomCenter)
            )
        }
        return
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (!isLandscape) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    MainTab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = currentTab == tab,
                            onClick = { currentTab = tab },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label, fontSize = 11.sp) }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (isLandscape) {
                NavigationRail(
                    containerColor = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxHeight()
                ) {
                    MainTab.entries.forEach { tab ->
                        NavigationRailItem(
                            selected = currentTab == tab,
                            onClick = { currentTab = tab },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label, fontSize = 10.sp) }
                        )
                    }
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                when (currentTab) {
                    MainTab.LIVE -> LiveViewScreen(
                        settings = settings,
                        isDarkTheme = isDarkTheme,
                        localNet = localNet,
                        isAwayFromHome = isAwayFromHome,
                        isSameSubnetAway = isSameSubnetAway,
                        tailscaleStatus = tailscaleStatus,
                        cameras = cameras,
                        refreshNonce = streamRefreshNonce,
                        onRefreshAll = vm::refreshStreams,
                        onToggleTheme = { vm.toggleQuickLightDark(isDarkTheme) },
                        onChangeGridLayout = vm::setGridLayoutMode,
                        onToggleEmbeddedTailscale = vm::setEmbeddedTailscaleEnabled,
                        onQuickTailscalePillTap = vm::onQuickTailscaleModeToggle,
                        onOpenScanner = { currentTab = MainTab.SCANNER },
                        onOpenSettings = { currentTab = MainTab.SETTINGS },
                        onOpenSingleCamera = { cam -> focusedCameraId = cam.id }
                    )

                    MainTab.SCANNER -> ScannerScreen(
                        localNet = localNet,
                        existingCameras = cameras,
                        isScanning = isScanningLan,
                        scanProgress = scanProgress,
                        scanPhaseLabel = scanPhaseLabel,
                        discoveredDevices = discoveredDevices,
                        isTestingCamera = isTestingCamera,
                        rtspTestResult = rtspTestResult,
                        onRefreshNetwork = vm::refreshLocalNetworkInfo,
                        onStartScan = vm::startWifiLanScan,
                        onTestCameraRtsp = vm::testCameraRtsp,
                        onClearRtspTest = vm::clearRtspTestResult,
                        onConfirmPairDevice = { dev, name, brand, user, pass, mainPath, subPath ->
                            if (vm.addOrUpdateFromDiscovery(dev, name, brand, user, pass, mainPath, subPath)) {
                                currentTab = MainTab.LIVE
                            }
                        }
                    )

                    MainTab.CAMERAS -> CamerasManageScreen(
                        cameras = cameras,
                        isTestingCamera = isTestingCamera,
                        rtspTestResult = rtspTestResult,
                        onSaveCamera = { cam -> vm.upsertCamera(cam, disableDemoOnSave = true) },
                        onFill16Slots = vm::fillUpTo16DemoSlots,
                        onDeleteCamera = vm::removeCamera,
                        onTestCameraRtsp = vm::testCameraRtsp,
                        onClearTestResult = vm::clearRtspTestResult,
                        onCopiedNotice = vm::showMessage
                    )

                    MainTab.SETTINGS -> SettingsScreen(
                        settings = settings,
                        localNet = localNet,
                        isAwayFromHome = isAwayFromHome,
                        isSameSubnetAway = isSameSubnetAway,
                        tailscaleStatus = tailscaleStatus,
                        isProbingTailscale = isProbingTailscale,
                        updateState = updateState,
                        onUpdateSettings = vm::updateSettings,
                        onRefreshNetwork = vm::refreshLocalNetworkInfo,
                        onToggleEmbeddedTailscale = vm::setEmbeddedTailscaleEnabled,
                        onStartTailscaleWithKey = vm::startEmbeddedTailscaleNow,
                        onRequestTailscaleLogin = vm::requestTailscaleInteractiveLogin,
                        onLogoutTailscale = vm::logoutEmbeddedTailscale,
                        onProbeTailscaleHome = vm::probeTailscaleHome,
                        onCheckForUpdate = { url -> vm.checkForUpdate(silent = false, overrideUrl = url) },
                        onDownloadUpdate = vm::downloadAndInstallUpdate,
                        onResetDefaults = vm::resetToDefaultCameras,
                        onNotice = vm::showMessage
                    )
                }
            }
        }
    }
}
