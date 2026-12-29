package com.dahuacam.viewer.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ControlCamera
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Sd
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.dahuacam.viewer.data.RtspUrlBuilder
import com.dahuacam.viewer.model.AppSettings
import com.dahuacam.viewer.model.CameraBrand
import com.dahuacam.viewer.model.CameraChannel
import com.dahuacam.viewer.model.CameraLimits
import com.dahuacam.viewer.model.EmbeddedTailscaleState
import com.dahuacam.viewer.model.GridLayoutMode
import com.dahuacam.viewer.model.RemoteAccessMode
import com.dahuacam.viewer.model.TailscaleStatus
import com.dahuacam.viewer.network.LanScanner
import com.dahuacam.viewer.network.TailscaleTunnelManager
import com.dahuacam.viewer.network.TalkbackState
import com.dahuacam.viewer.ui.components.FrameCaptureController
import com.dahuacam.viewer.ui.components.KeepScreenOnEffect
import com.dahuacam.viewer.ui.components.RtspPlayerView
import com.dahuacam.viewer.ui.theme.AlertRed
import com.dahuacam.viewer.ui.theme.EzvizSky
import com.dahuacam.viewer.ui.theme.ImouAmber
import com.dahuacam.viewer.ui.theme.LiveGreen
import com.dahuacam.viewer.ui.theme.OutlineDark
import com.dahuacam.viewer.ui.theme.PrimaryCyan
import com.dahuacam.viewer.ui.theme.SurfaceDark
import com.dahuacam.viewer.ui.theme.SurfaceVariantDark
import com.dahuacam.viewer.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
fun LiveViewScreen(
    settings: AppSettings,
    isDarkTheme: Boolean,
    localNet: LanScanner.LocalNetworkInfo?,
    isAwayFromHome: Boolean,
    isSameSubnetAway: Boolean,
    tailscaleStatus: TailscaleStatus,
    cameras: List<CameraChannel>,
    refreshNonce: Int,
    onRefreshAll: () -> Unit,
    onToggleTheme: () -> Unit,
    onChangeGridLayout: (GridLayoutMode) -> Unit,
    onToggleEmbeddedTailscale: (Boolean) -> Unit,
    onQuickTailscalePillTap: () -> Unit,
    onOpenScanner: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSingleCamera: (CameraChannel) -> Unit
) {
    KeepScreenOnEffect(enabled = settings.keepScreenOn && !settings.demoMode)

    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    var globalMuted by remember { mutableStateOf(true) }
    var currentPage by remember { mutableIntStateOf(0) }
    val enabledCameras = remember(cameras) { cameras.filter { it.enabled }.take(CameraLimits.MAX_CAMERAS) }
    val layoutMode = settings.gridLayoutMode

    val totalPages = remember(enabledCameras.size, layoutMode) {
        if (enabledCameras.isEmpty()) 1
        else ((enabledCameras.size + layoutMode.pageSize - 1) / layoutMode.pageSize).coerceAtLeast(1)
    }

    LaunchedEffect(totalPages) {
        if (currentPage >= totalPages) currentPage = (totalPages - 1).coerceAtLeast(0)
    }

    val startIdx = currentPage * layoutMode.pageSize
    val visibleCameras = remember(enabledCameras, currentPage, layoutMode) {
        if (enabledCameras.isEmpty()) emptyList()
        else enabledCameras.subList(
            startIdx.coerceAtMost(enabledCameras.size),
            (startIdx + layoutMode.pageSize).coerceAtMost(enabledCameras.size)
        )
    }

    val hasAnyRemote = remember(enabledCameras, settings, tailscaleStatus) {
        tailscaleStatus.isConnected || enabledCameras.any { RtspUrlBuilder.hasRemoteConfigured(it, settings) }
    }
    val usingTailscaleNow = remember(settings, isAwayFromHome, tailscaleStatus) {
        tailscaleStatus.isConnected && TailscaleTunnelManager.shouldUseTunnel(settings, isAwayFromHome)
    }

    fun handleTailscalePillClick() {
        when {
            tailscaleStatus.state == EmbeddedTailscaleState.NEEDS_LOGIN && tailscaleStatus.authUrl.isNotBlank() -> {
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(tailscaleStatus.authUrl)))
                }.onFailure { onOpenSettings() }
            }
            tailscaleStatus.state == EmbeddedTailscaleState.NEEDS_LOGIN ||
                tailscaleStatus.state == EmbeddedTailscaleState.STARTING -> {
                onOpenSettings()
            }
            tailscaleStatus.isConnected && usingTailscaleNow && settings.remoteAccessMode == RemoteAccessMode.AUTO -> {
                onOpenSettings()
            }
            else -> onQuickTailscalePillTap()
        }
    }

    val pulse = rememberInfiniteTransition(label = "live_dot")
    val dotAlpha by pulse.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1100), RepeatMode.Reverse),
        label = "dot_alpha"
    )

    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        if (isLandscape) {
            // Compact single-row Landscape Header (saves vertical space for full widescreen camera grid!)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surface)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .background(
                                (if (settings.demoMode) ImouAmber else if (isAwayFromHome && !hasAnyRemote) AlertRed else LiveGreen).copy(alpha = dotAlpha),
                                CircleShape
                            )
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "${settings.systemName} (${enabledCameras.size}/${CameraLimits.MAX_CAMERAS})",
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    GridLayoutMode.entries.forEach { mode ->
                        val selected = mode == layoutMode
                        Surface(
                            onClick = {
                                onChangeGridLayout(mode)
                                currentPage = 0
                            },
                            shape = RoundedCornerShape(6.dp),
                            color = if (selected) colors.primary.copy(alpha = 0.2f) else colors.surfaceVariant,
                            border = BorderStroke(1.dp, if (selected) colors.primary else colors.outline)
                        ) {
                            Text(
                                text = mode.label,
                                color = if (selected) colors.primary else colors.onSurfaceVariant,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                    TailscaleQuickPill(
                        tailscaleStatus = tailscaleStatus,
                        usingTailscaleNow = usingTailscaleNow,
                        isAwayFromHome = isAwayFromHome,
                        compact = true,
                        onClick = { handleTailscalePillClick() }
                    )
                    HeaderPillIconButton(
                        icon = if (isDarkTheme) Icons.Default.LightMode else Icons.Default.DarkMode,
                        contentDescription = "Sáng/Tối",
                        sizeDp = 30,
                        onClick = onToggleTheme
                    )
                    HeaderPillIconButton(
                        icon = if (globalMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = "Âm thanh",
                        active = !globalMuted,
                        sizeDp = 30,
                        onClick = { globalMuted = !globalMuted }
                    )
                    HeaderPillIconButton(
                        icon = Icons.Default.Refresh,
                        contentDescription = "Tải lại",
                        sizeDp = 30,
                        onClick = onRefreshAll
                    )
                }
            }
        } else {
            // Portrait Full Header Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(colors.surface, colors.background)))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .background(colors.primary.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                            .border(1.dp, colors.primary.copy(alpha = 0.35f), RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isAwayFromHome && !hasAnyRemote && !settings.demoMode) Icons.Default.CloudOff else Icons.Default.Wifi,
                            contentDescription = null,
                            tint = if (isAwayFromHome && !hasAnyRemote && !settings.demoMode) ImouAmber else colors.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            text = settings.systemName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = colors.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .background(
                                        (if (settings.demoMode) ImouAmber else if (isAwayFromHome && !hasAnyRemote) AlertRed else LiveGreen).copy(alpha = dotAlpha),
                                        CircleShape
                                    )
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = when {
                                    settings.demoMode -> "Demo • ${enabledCameras.size}/${CameraLimits.MAX_CAMERAS} camera"
                                    usingTailscaleNow -> "Tailscale tích hợp (${tailscaleStatus.selfIp.ifBlank { "OK" }}) • ${enabledCameras.size} cam"
                                    tailscaleStatus.state == EmbeddedTailscaleState.STARTING -> "Đang nối Tailscale tích hợp..."
                                    tailscaleStatus.state == EmbeddedTailscaleState.NEEDS_LOGIN -> "Tailscale chờ đăng nhập • Bấm để xác thực"
                                    localNet?.hasVpnTunnel == true -> "VPN Từ xa • ${enabledCameras.size}/${CameraLimits.MAX_CAMERAS} cam"
                                    isSameSubnetAway && hasAnyRemote -> "Wi-Fi nơi khác (${localNet?.subnetPrefix}.x) • Chế độ Từ xa"
                                    isSameSubnetAway -> "Wi-Fi nơi khác (trùng ${localNet?.subnetPrefix}.x) • Chưa bật TS"
                                    isAwayFromHome && hasAnyRemote -> "Chế độ Từ xa (4G/5G) • ${enabledCameras.size} cam"
                                    isAwayFromHome -> "Ngoài mạng nhà (4G/5G) • Chưa bật Từ xa"
                                    else -> "${localNet?.deviceIp ?: "LAN"} • ${enabledCameras.size}/${CameraLimits.MAX_CAMERAS} cam"
                                },
                                fontSize = 11.sp,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TailscaleQuickPill(
                        tailscaleStatus = tailscaleStatus,
                        usingTailscaleNow = usingTailscaleNow,
                        isAwayFromHome = isAwayFromHome,
                        compact = false,
                        onClick = { handleTailscalePillClick() }
                    )
                    HeaderPillIconButton(
                        icon = if (isDarkTheme) Icons.Default.LightMode else Icons.Default.DarkMode,
                        contentDescription = "Đổi giao diện Sáng/Tối",
                        onClick = onToggleTheme
                    )
                    HeaderPillIconButton(
                        icon = if (globalMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = "Âm thanh",
                        active = !globalMuted,
                        onClick = { globalMuted = !globalMuted }
                    )
                    HeaderPillIconButton(
                        icon = Icons.Default.Refresh,
                        contentDescription = "Tải lại",
                        onClick = onRefreshAll
                    )
                }
            }

            // Grid Layout Selector Strip (1x1 | 2x2 | 3x3 | 4x4)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surface)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    GridLayoutMode.entries.forEach { mode ->
                        val selected = mode == layoutMode
                        Surface(
                            onClick = {
                                onChangeGridLayout(mode)
                                currentPage = 0
                            },
                            shape = RoundedCornerShape(8.dp),
                            color = if (selected) colors.primary.copy(alpha = 0.18f) else colors.surfaceVariant,
                            border = BorderStroke(1.dp, if (selected) colors.primary else colors.outline)
                        ) {
                            Text(
                                text = mode.label,
                                color = if (selected) colors.primary else colors.onSurfaceVariant,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }

                Text(
                    text = if (totalPages > 1) {
                        "Trang ${currentPage + 1}/$totalPages"
                    } else {
                        "Tối đa ${CameraLimits.MAX_CAMERAS} cam"
                    },
                    fontSize = 11.sp,
                    color = colors.onSurfaceVariant,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        HorizontalDivider(color = colors.outline.copy(alpha = 0.6f))

        // Helpful Away-from-home (4G/5G) / Tailscale login banner
        if (!settings.demoMode && tailscaleStatus.state == EmbeddedTailscaleState.NEEDS_LOGIN && !isLandscape) {
            Surface(
                color = colors.primary.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                shape = RoundedCornerShape(10.dp)
            ) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Tailscale tích hợp đang chờ đăng nhập 1 lần để xem camera từ xa.",
                        fontSize = 11.sp,
                        color = colors.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = {
                        if (tailscaleStatus.authUrl.isNotBlank()) {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(tailscaleStatus.authUrl)))
                            }
                        } else {
                            onOpenSettings()
                        }
                    }) {
                        Text(
                            text = if (tailscaleStatus.authUrl.isNotBlank()) "Đăng nhập" else "Mở Cài đặt",
                            color = colors.primary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        } else if (!settings.demoMode && isAwayFromHome && !hasAnyRemote && !isLandscape) {
            Surface(
                color = ImouAmber.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, ImouAmber.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                shape = RoundedCornerShape(10.dp)
            ) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = when {
                            tailscaleStatus.state == EmbeddedTailscaleState.STARTING ->
                                "Đang tự động kết nối Tailscale tích hợp về nhà..."
                            isSameSubnetAway ->
                                "Phát hiện Wi-Fi nơi khác (trùng dải ${localNet?.subnetPrefix ?: settings.homeSubnetPrefix}.x). Bật Tailscale tích hợp để xem camera ngay!"
                            else ->
                                "Đang ở ngoài mạng nhà (4G/5G/Wi-Fi khác). Bật Tailscale tích hợp để xem camera ngay!"
                        },
                        fontSize = 11.sp,
                        color = colors.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    if (tailscaleStatus.state == EmbeddedTailscaleState.STARTING) {
                        CircularProgressIndicator(
                            modifier = Modifier.padding(end = 10.dp).size(16.dp),
                            strokeWidth = 2.dp,
                            color = ImouAmber
                        )
                    } else {
                        TextButton(onClick = {
                            onToggleEmbeddedTailscale(true)
                            onOpenSettings()
                        }) {
                            Text("Bật Tailscale", color = ImouAmber, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                        }
                    }
                }
            }
        } else if (settings.demoMode && !isLandscape) {
            Surface(
                color = colors.primary.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.35f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                shape = RoundedCornerShape(10.dp)
            ) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Hỗ trợ tối đa 16 cam trực tiếp (không cần đầu ghi). Bấm Quét để thêm.",
                        fontSize = 11.sp,
                        color = colors.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onOpenScanner) {
                        Icon(Icons.Default.Radar, contentDescription = null, tint = colors.primary, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Quét ngay", color = colors.primary, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                    }
                }
            }
        }

        // Camera Grid / List Area
        if (layoutMode == GridLayoutMode.LIST_1X1) {
            LazyColumn(
                contentPadding = PaddingValues(if (isLandscape) 8.dp else 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                itemsIndexed(visibleCameras, key = { _, cam -> cam.id }) { idx, cam ->
                    CameraTileCard(
                        settings = settings,
                        isAwayFromHome = isAwayFromHome,
                        camera = cam,
                        slotNumber = startIdx + idx + 1,
                        highQuality = false,
                        muted = globalMuted,
                        refreshNonce = refreshNonce,
                        aspectRatio = 16f / 9f,
                        compact = false,
                        onClick = { onOpenSingleCamera(cam) }
                    )
                }
            }
        } else {
            val isCompact = layoutMode.columns >= 3 || (isLandscape && layoutMode.columns >= 2)
            val spacing = if (layoutMode.columns == 4) 4.dp else if (isLandscape) 6.dp else if (layoutMode.columns == 3) 6.dp else 10.dp
            val aspect = if (isLandscape) {
                when (layoutMode) {
                    GridLayoutMode.GRID_2X2 -> 16f / 8.5f
                    GridLayoutMode.GRID_3X3 -> 16f / 9.5f
                    GridLayoutMode.GRID_4X4 -> 16f / 10f
                    GridLayoutMode.LIST_1X1 -> 16f / 9f
                }
            } else {
                when (layoutMode) {
                    GridLayoutMode.GRID_2X2 -> 4f / 3.4f
                    GridLayoutMode.GRID_3X3 -> 1f
                    GridLayoutMode.GRID_4X4 -> 0.85f
                    GridLayoutMode.LIST_1X1 -> 16f / 9f
                }
            }

            LazyVerticalGrid(
                columns = GridCells.Fixed(layoutMode.columns),
                contentPadding = PaddingValues(if (isCompact) 6.dp else 10.dp),
                verticalArrangement = Arrangement.spacedBy(spacing),
                horizontalArrangement = Arrangement.spacedBy(spacing),
                modifier = Modifier.weight(1f)
            ) {
                itemsIndexed(visibleCameras, key = { _, cam -> cam.id }) { idx, cam ->
                    CameraTileCard(
                        settings = settings,
                        isAwayFromHome = isAwayFromHome,
                        camera = cam,
                        slotNumber = startIdx + idx + 1,
                        highQuality = false,
                        muted = globalMuted,
                        refreshNonce = refreshNonce,
                        aspectRatio = aspect,
                        compact = layoutMode.columns >= 3,
                        onClick = { onOpenSingleCamera(cam) }
                    )
                }
            }
        }

        // Multi-Page Control Strip
        if (totalPages > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surface)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(
                    onClick = { if (currentPage > 0) currentPage-- },
                    enabled = currentPage > 0,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(Icons.Default.ChevronLeft, contentDescription = "Trang trước")
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (p in 0 until totalPages) {
                        val selected = p == currentPage
                        val fromCam = p * layoutMode.pageSize + 1
                        val toCam = ((p + 1) * layoutMode.pageSize).coerceAtMost(enabledCameras.size)
                        Surface(
                            onClick = { currentPage = p },
                            shape = RoundedCornerShape(8.dp),
                            color = if (selected) colors.primary else colors.surfaceVariant,
                            border = BorderStroke(1.dp, if (selected) colors.primary else colors.outline)
                        ) {
                            Text(
                                text = "$fromCam–$toCam",
                                color = if (selected) colors.onPrimary else colors.onSurface,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                IconButton(
                    onClick = { if (currentPage < totalPages - 1) currentPage++ },
                    enabled = currentPage < totalPages - 1,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(Icons.Default.ChevronRight, contentDescription = "Trang sau")
                }
            }
        }
    }
}

@Composable
private fun TailscaleQuickPill(
    tailscaleStatus: TailscaleStatus,
    usingTailscaleNow: Boolean,
    isAwayFromHome: Boolean,
    compact: Boolean,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val (label, accent, active) = when {
        usingTailscaleNow -> Triple("TS", LiveGreen, true)
        tailscaleStatus.state == EmbeddedTailscaleState.STARTING -> Triple("TS…", colors.primary, true)
        tailscaleStatus.state == EmbeddedTailscaleState.NEEDS_LOGIN -> Triple("TS!", ImouAmber, true)
        tailscaleStatus.state == EmbeddedTailscaleState.ERROR -> Triple("TS!", AlertRed, true)
        isAwayFromHome -> Triple("TS", ImouAmber, false)
        else -> Triple("LAN", colors.onSurfaceVariant, false)
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (active) accent.copy(alpha = 0.18f) else colors.surfaceVariant,
        border = BorderStroke(1.dp, if (active || isAwayFromHome) accent.copy(alpha = 0.7f) else colors.outline),
        modifier = Modifier.height(if (compact) 30.dp else 36.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = if (compact) 7.dp else 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .background(if (active) accent else colors.onSurfaceVariant.copy(alpha = 0.5f), CircleShape)
            )
            Text(
                text = label,
                color = if (active || isAwayFromHome) accent else colors.onSurface,
                fontSize = if (compact) 10.sp else 11.sp,
                fontWeight = FontWeight.ExtraBold
            )
        }
    }
}

@Composable
private fun HeaderPillIconButton(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean = false,
    sizeDp: Int = 36,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (active) colors.primary.copy(alpha = 0.18f) else colors.surfaceVariant,
        border = BorderStroke(1.dp, if (active) colors.primary else colors.outline),
        modifier = Modifier.size(sizeDp.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (active) colors.primary else colors.onSurface,
                modifier = Modifier.size((sizeDp * 0.52f).dp)
            )
        }
    }
}

@Composable
private fun CameraTileCard(
    settings: AppSettings,
    isAwayFromHome: Boolean,
    camera: CameraChannel,
    slotNumber: Int,
    highQuality: Boolean,
    muted: Boolean,
    refreshNonce: Int,
    aspectRatio: Float,
    compact: Boolean,
    onClick: () -> Unit
) {
    val rtspUrl = remember(camera, highQuality, settings, isAwayFromHome, refreshNonce) {
        RtspUrlBuilder.buildLiveUrl(camera, highQuality = highQuality, settings = settings, isAwayFromHome = isAwayFromHome)
    }
    val mainFallbackUrl = remember(camera, settings, isAwayFromHome, refreshNonce) {
        RtspUrlBuilder.buildLiveUrl(camera, highQuality = true, settings = settings, isAwayFromHome = isAwayFromHome)
    }
    val isCameraConfigured = remember(camera, settings) {
        camera.customMainRtsp.isNotBlank() ||
            camera.remoteStreamUrl.isNotBlank() ||
            (camera.ip.trim().count { it == '.' } == 3 && !camera.ip.contains("xxx") && camera.password.isNotBlank())
    }
    val brandColor = when (camera.brand) {
        CameraBrand.IMOU -> ImouAmber
        CameraBrand.EZVIZ -> EzvizSky
        CameraBrand.ONVIF -> PrimaryCyan
    }

    Card(
        shape = RoundedCornerShape(if (compact) 10.dp else 14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(aspectRatio)
        ) {
            RtspPlayerView(
                rtspUrl = rtspUrl,
                fallbackMainUrl = mainFallbackUrl,
                isConfigured = isCameraConfigured,
                useTcp = settings.useTcpTransport,
                autoReconnect = settings.autoReconnect,
                muted = muted,
                demoMode = settings.demoMode,
                cameraName = camera.name,
                brand = camera.brand,
                cameraIp = camera.ip,
                highQuality = highQuality,
                refreshNonce = refreshNonce,
                fillFrame = true,
                compact = compact,
                modifier = Modifier.fillMaxSize()
            )

            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(if (compact) 4.dp else 8.dp)
                    .background(Color(0xB3070B14), RoundedCornerShape(5.dp))
                    .border(1.dp, brandColor.copy(alpha = 0.6f), RoundedCornerShape(5.dp))
                    .padding(horizontal = if (compact) 4.dp else 6.dp, vertical = if (compact) 1.dp else 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.size(4.dp).background(brandColor, CircleShape))
                Spacer(Modifier.width(3.dp))
                Text(
                    text = if (compact) "C$slotNumber" else "C$slotNumber • ${camera.brand.label.uppercase()}",
                    color = brandColor,
                    fontSize = if (compact) 8.sp else 9.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }

            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD060A12))))
                    .padding(horizontal = if (compact) 5.dp else 9.dp, vertical = if (compact) 4.dp else 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = camera.name,
                        color = Color.White,
                        fontSize = if (compact) 9.sp else 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!compact && camera.ip.isNotBlank()) {
                        Text(
                            text = when {
                                rtspUrl.contains("@127.0.0.1:") || rtspUrl.contains("://127.0.0.1:") -> "Tailscale • ${camera.ip}"
                                RtspUrlBuilder.shouldUseRemote(settings, isAwayFromHome, camera) -> "Từ xa • ${settings.remoteHost.ifBlank { "Relay" }}"
                                else -> camera.ip
                            },
                            color = TextSecondary,
                            fontSize = 9.sp,
                            maxLines = 1
                        )
                    }
                }
                if (!compact) {
                    Spacer(Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .background(PrimaryCyan.copy(alpha = 0.22f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = if (highQuality) "HD" else "SD",
                            fontSize = 9.sp,
                            color = PrimaryCyan,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SingleCameraScreen(
    settings: AppSettings,
    isAwayFromHome: Boolean,
    camera: CameraChannel,
    refreshNonce: Int,
    talkbackState: TalkbackState,
    micLevel: Float,
    onBack: () -> Unit,
    onCaptureFrame: (Bitmap?) -> Unit,
    onPtzCommand: (code: String, start: Boolean) -> Unit,
    onStartTalk: () -> Unit,
    onStopTalk: () -> Unit,
    onClearTalkError: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    KeepScreenOnEffect(enabled = settings.keepScreenOn)

    val context = LocalContext.current
    val activity = context as? Activity
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val captureController = remember { FrameCaptureController() }

    var highQuality by remember { mutableStateOf(true) }
    var muted by remember { mutableStateOf(false) }
    var showPtzPad by remember { mutableStateOf(false) }
    var showLandscapeOverlay by remember { mutableStateOf(true) }
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    var localNonce by remember { mutableIntStateOf(refreshNonce) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onStartTalk()
        } else {
            onShowMessage("Cần cấp quyền Micro để sử dụng tính năng đàm thoại 2 chiều.")
        }
    }

    fun toggleTalkback() {
        when (talkbackState) {
            is TalkbackState.Active, is TalkbackState.Connecting -> onStopTalk()
            else -> {
                val hasPermission = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                if (hasPermission) {
                    onStartTalk()
                } else {
                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
        }
    }

    LaunchedEffect(talkbackState) {
        if (talkbackState is TalkbackState.Error) {
            onShowMessage(talkbackState.message)
            onClearTalkError()
        }
    }

    // Auto-hide landscape overlay controls after 4 seconds unless PTZ or Talkback is active
    LaunchedEffect(isLandscape, showLandscapeOverlay, showPtzPad, talkbackState) {
        if (isLandscape && showLandscapeOverlay && !showPtzPad && talkbackState !is TalkbackState.Active) {
            delay(4000L)
            showLandscapeOverlay = false
        }
    }

    // True immersive fullscreen in Landscape (hide system bars cleanly, restore on Portrait / dispose)
    DisposableEffect(isLandscape) {
        val window = activity?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            if (isLandscape) {
                controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            val w = activity?.window
            if (w != null) {
                WindowCompat.getInsetsController(w, w.decorView).show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            onStopTalk()
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    val rtspUrl = remember(camera, highQuality, settings, isAwayFromHome, refreshNonce, localNonce) {
        RtspUrlBuilder.buildLiveUrl(camera, highQuality = highQuality, settings = settings, isAwayFromHome = isAwayFromHome)
    }
    val mainFallbackUrl = remember(camera, settings, isAwayFromHome, refreshNonce, localNonce) {
        RtspUrlBuilder.buildLiveUrl(camera, highQuality = true, settings = settings, isAwayFromHome = isAwayFromHome)
    }
    val isCameraConfigured = remember(camera, settings) {
        camera.customMainRtsp.isNotBlank() ||
            camera.remoteStreamUrl.isNotBlank() ||
            (camera.ip.trim().count { it == '.' } == 3 && !camera.ip.contains("xxx") && camera.password.isNotBlank())
    }

    val isTalking = talkbackState is TalkbackState.Active
    val isTalkConnecting = talkbackState is TalkbackState.Connecting

    val videoCanvas: @Composable (Modifier) -> Unit = { boxMod ->
        Box(
            modifier = boxMod
                .clip(RoundedCornerShape(0.dp))
                .pointerInput(isLandscape) {
                    detectTapGestures(
                        onTap = {
                            if (isLandscape) {
                                showLandscapeOverlay = !showLandscapeOverlay
                            }
                        },
                        onDoubleTap = {
                            if (scale > 1.2f) {
                                scale = 1f
                                offsetX = 0f
                                offsetY = 0f
                            } else {
                                scale = 2.5f
                            }
                        }
                    )
                }
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val newScale = (scale * zoom).coerceIn(1f, 4f)
                        scale = newScale
                        if (newScale > 1f) {
                            offsetX = (offsetX + pan.x).coerceIn(-650f, 650f)
                            offsetY = (offsetY + pan.y).coerceIn(-450f, 450f)
                        } else {
                            offsetX = 0f
                            offsetY = 0f
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            RtspPlayerView(
                rtspUrl = rtspUrl,
                fallbackMainUrl = mainFallbackUrl,
                isConfigured = isCameraConfigured,
                useTcp = settings.useTcpTransport,
                autoReconnect = settings.autoReconnect,
                muted = muted,
                demoMode = settings.demoMode,
                cameraName = camera.name,
                brand = camera.brand,
                cameraIp = camera.ip,
                highQuality = highQuality,
                refreshNonce = localNonce,
                fillFrame = false,
                captureController = captureController,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offsetX,
                        translationY = offsetY
                    )
            )

            // Live Talking Indicator + Voice Meter Pill
            if (isTalking || isTalkConnecting) {
                Surface(
                    color = Color(0xDD111827),
                    border = BorderStroke(1.dp, if (isTalking) AlertRed else PrimaryCyan),
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = if (isLandscape) 56.dp else 12.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isTalkConnecting) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = PrimaryCyan)
                            Spacer(Modifier.width(8.dp))
                            Text("Đang mở kênh đàm thoại...", color = Color.White, fontSize = 11.sp)
                        } else {
                            Icon(Icons.Default.Mic, contentDescription = null, tint = AlertRed, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Đang nói • ${(talkbackState as? TalkbackState.Active)?.protocolLabel.orEmpty()}",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.width(10.dp))
                            LinearProgressIndicator(
                                progress = { micLevel.coerceIn(0.08f, 1f) },
                                color = AlertRed,
                                trackColor = Color.White.copy(alpha = 0.2f),
                                modifier = Modifier.width(48.dp).height(5.dp).clip(RoundedCornerShape(3.dp))
                            )
                        }
                    }
                }
            }

            if (scale > 1.05f) {
                Surface(
                    color = Color(0xBB070B14),
                    border = BorderStroke(1.dp, PrimaryCyan.copy(alpha = 0.6f)),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp)
                        .clickable {
                            scale = 1f
                            offsetX = 0f
                            offsetY = 0f
                        }
                ) {
                    Text(
                        text = String.format(Locale.US, "Zoom %.1fx • Đặt lại", scale),
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
        }
    }

    if (isLandscape) {
        // TRUE FULLSCREEN LANDSCAPE MODE: 100% video + translucent auto-hiding floating overlay controls!
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            videoCanvas(Modifier.fillMaxSize())

            // Top translucent overlay bar
            AnimatedVisibility(
                visible = showLandscapeOverlay,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)))
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = {
                        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                        onBack()
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại", tint = Color.White)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(camera.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1)
                        Text(
                            "${camera.brand.label} • ${camera.ip} • ${if (highQuality) "HD" else "SD"}",
                            color = Color.White.copy(alpha = 0.75f),
                            fontSize = 11.sp
                        )
                    }
                    IconButton(onClick = { localNonce++ }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Tải lại", tint = Color.White)
                    }
                    IconButton(onClick = {
                        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    }) {
                        Icon(Icons.Default.FullscreenExit, contentDescription = "Thoát xoay ngang", tint = Color.White)
                    }
                }
            }

            // Floating compact PTZ on right side in Landscape
            AnimatedVisibility(
                visible = showPtzPad,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 16.dp)
            ) {
                Surface(
                    color = Color(0xBB0B1220),
                    border = BorderStroke(1.dp, PrimaryCyan.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        PtzHoldButton(Icons.Default.KeyboardArrowUp, "Lên", sizeDp = 40) { onPtzCommand("Up", it) }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            PtzHoldButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Trái", sizeDp = 40) { onPtzCommand("Left", it) }
                            Text("PTZ", color = PrimaryCyan, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                            PtzHoldButton(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Phải", sizeDp = 40) { onPtzCommand("Right", it) }
                        }
                        PtzHoldButton(Icons.Default.KeyboardArrowDown, "Xuống", sizeDp = 40) { onPtzCommand("Down", it) }
                    }
                }
            }

            // Bottom translucent floating control dock
            AnimatedVisibility(
                visible = showLandscapeOverlay,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                        .padding(vertical = 10.dp, horizontal = 24.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    CameraControlButton(
                        icon = if (isTalking) Icons.Default.Mic else Icons.Default.MicOff,
                        label = if (isTalking) "Đang nói" else "Đàm thoại",
                        active = isTalking || isTalkConnecting,
                        activeColor = AlertRed,
                        onClick = ::toggleTalkback
                    )
                    CameraControlButton(
                        icon = Icons.Default.CameraAlt,
                        label = "Chụp ảnh",
                        onClick = {
                            if (settings.demoMode) onCaptureFrame(null) else captureController.captureFrame(onCaptureFrame)
                        }
                    )
                    CameraControlButton(
                        icon = if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                        label = if (muted) "Tắt tiếng" else "Âm thanh",
                        active = !muted,
                        onClick = { muted = !muted }
                    )
                    CameraControlButton(
                        icon = if (highQuality) Icons.Default.HighQuality else Icons.Default.Sd,
                        label = if (highQuality) "HD" else "SD",
                        active = highQuality,
                        onClick = { highQuality = !highQuality }
                    )
                    CameraControlButton(
                        icon = Icons.Default.ControlCamera,
                        label = "PTZ",
                        active = showPtzPad,
                        onClick = { showPtzPad = !showPtzPad }
                    )
                }
            }
        }
    } else {
        // PORTRAIT MODE: Clean header + centered full-width video + bottom dock + expandable PTZ
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SurfaceDark)
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = {
                    activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    onBack()
                }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại", tint = Color.White)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = camera.name,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${camera.brand.label} • ${camera.ip} • ${if (highQuality) "Main Stream (HD)" else "Sub Stream (SD)"}",
                        fontSize = 11.sp,
                        color = TextSecondary
                    )
                }
                IconButton(onClick = { localNonce++ }) {
                    Icon(Icons.Default.Refresh, contentDescription = "Tải lại", tint = Color.White)
                }
                IconButton(onClick = {
                    activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                }) {
                    Icon(Icons.Default.Fullscreen, contentDescription = "Xoay ngang toàn màn hình", tint = Color.White)
                }
            }

            videoCanvas(Modifier.fillMaxWidth().weight(1f))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SurfaceDark)
                    .padding(vertical = 10.dp, horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                CameraControlButton(
                    icon = if (isTalking) Icons.Default.Mic else Icons.Default.MicOff,
                    label = if (isTalking) "Đang nói" else "Đàm thoại",
                    active = isTalking || isTalkConnecting,
                    activeColor = AlertRed,
                    onClick = ::toggleTalkback
                )
                CameraControlButton(
                    icon = Icons.Default.CameraAlt,
                    label = "Chụp ảnh",
                    onClick = {
                        if (settings.demoMode) onCaptureFrame(null) else captureController.captureFrame(onCaptureFrame)
                    }
                )
                CameraControlButton(
                    icon = if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                    label = if (muted) "Tắt tiếng" else "Âm thanh",
                    active = !muted,
                    onClick = { muted = !muted }
                )
                CameraControlButton(
                    icon = if (highQuality) Icons.Default.HighQuality else Icons.Default.Sd,
                    label = if (highQuality) "HD" else "SD",
                    active = highQuality,
                    onClick = { highQuality = !highQuality }
                )
                CameraControlButton(
                    icon = Icons.Default.ControlCamera,
                    label = "PTZ",
                    active = showPtzPad,
                    onClick = { showPtzPad = !showPtzPad }
                )
            }

            AnimatedVisibility(
                visible = showPtzPad,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                PtzControlPad(
                    camera = camera,
                    onPtzCommand = onPtzCommand
                )
            }
        }
    }
}

@Composable
private fun CameraControlButton(
    icon: ImageVector,
    label: String,
    active: Boolean = false,
    activeColor: Color = PrimaryCyan,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .background(
                    if (active) activeColor.copy(alpha = 0.22f) else SurfaceVariantDark,
                    CircleShape
                )
                .border(1.dp, if (active) activeColor else OutlineDark, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) activeColor else Color.White,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            fontSize = 10.sp,
            color = if (active) activeColor else TextSecondary,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

@Composable
private fun PtzControlPad(
    camera: CameraChannel,
    onPtzCommand: (code: String, start: Boolean) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SurfaceVariantDark)
            .padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = if (camera.brand == CameraBrand.EZVIZ) {
                "PTZ trực tiếp qua ONVIF (một số dòng Ezviz có thể khóa PTZ nội bộ)"
            } else {
                "Điều khiển PTZ trực tiếp qua Wi-Fi/LAN — Nhấn giữ để xoay"
            },
            fontSize = 11.sp,
            color = TextSecondary
        )
        Spacer(Modifier.height(10.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(26.dp)
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                PtzHoldButton(Icons.Default.KeyboardArrowUp, "Lên") { onPtzCommand("Up", it) }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    PtzHoldButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Trái") { onPtzCommand("Left", it) }
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .background(SurfaceDark, CircleShape)
                            .border(1.dp, OutlineDark, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("PTZ", fontSize = 10.sp, color = PrimaryCyan, fontWeight = FontWeight.Bold)
                    }
                    PtzHoldButton(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Phải") { onPtzCommand("Right", it) }
                }
                PtzHoldButton(Icons.Default.KeyboardArrowDown, "Xuống") { onPtzCommand("Down", it) }
            }

            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PtzHoldButton(Icons.Default.Add, "Zoom +") { onPtzCommand("ZoomTele", it) }
                PtzHoldButton(Icons.Default.Remove, "Zoom -") { onPtzCommand("ZoomWide", it) }
            }
        }
    }
}

@Composable
private fun PtzHoldButton(
    icon: ImageVector,
    contentDescription: String,
    sizeDp: Int = 48,
    onPressChanged: (Boolean) -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    LaunchedEffect(interactionSource) {
        interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is PressInteraction.Press -> onPressChanged(true)
                is PressInteraction.Release, is PressInteraction.Cancel -> onPressChanged(false)
            }
        }
    }

    Button(
        onClick = {},
        interactionSource = interactionSource,
        shape = CircleShape,
        contentPadding = PaddingValues(0.dp),
        colors = ButtonDefaults.buttonColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, PrimaryCyan.copy(alpha = 0.55f)),
        modifier = Modifier.size(sizeDp.dp)
    ) {
        Icon(icon, contentDescription = contentDescription, tint = Color.White)
    }
}
