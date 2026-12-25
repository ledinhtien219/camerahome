package com.dahuacam.viewer.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dahuacam.viewer.BuildConfig
import com.dahuacam.viewer.logging.AppLogger
import com.dahuacam.viewer.logging.LogLevel
import com.dahuacam.viewer.model.AppSettings
import com.dahuacam.viewer.model.AppThemeMode
import com.dahuacam.viewer.model.RemoteAccessMode
import com.dahuacam.viewer.model.UpdateReleaseInfo
import com.dahuacam.viewer.model.UpdateUiState
import com.dahuacam.viewer.network.LanScanner
import com.dahuacam.viewer.ui.components.DiagnosticLogDialog
import com.dahuacam.viewer.ui.theme.AlertRed
import com.dahuacam.viewer.ui.theme.BgDark
import com.dahuacam.viewer.ui.theme.ImouAmber
import com.dahuacam.viewer.ui.theme.LiveGreen
import com.dahuacam.viewer.ui.theme.OutlineDark
import com.dahuacam.viewer.ui.theme.PrimaryCyan
import com.dahuacam.viewer.ui.theme.SurfaceDark
import com.dahuacam.viewer.ui.theme.TextSecondary

@Composable
fun SettingsScreen(
    settings: AppSettings,
    localNet: LanScanner.LocalNetworkInfo?,
    isAwayFromHome: Boolean,
    updateState: UpdateUiState,
    onUpdateSettings: (AppSettings) -> Unit,
    onRefreshNetwork: () -> Unit,
    onCheckForUpdate: (manifestUrl: String) -> Unit,
    onDownloadUpdate: (UpdateReleaseInfo) -> Unit,
    onResetDefaults: () -> Unit,
    onNotice: (String) -> Unit
) {
    var systemName by remember(settings.systemName) { mutableStateOf(settings.systemName) }
    var manifestUrl by remember(settings.updateManifestUrl) { mutableStateOf(settings.updateManifestUrl) }
    var remoteHost by remember(settings.remoteHost) { mutableStateOf(settings.remoteHost) }
    var homeSubnet by remember(settings.homeSubnetPrefix) { mutableStateOf(settings.homeSubnetPrefix) }
    var showLogViewer by remember { mutableStateOf(false) }

    val logEntries by AppLogger.entries.collectAsState()
    val lastCrash by AppLogger.lastCrashReport.collectAsState()
    val errorCount = remember(logEntries) {
        logEntries.count { it.level == LogLevel.ERROR || it.level == LogLevel.CRASH }
    }

    if (showLogViewer) {
        DiagnosticLogDialog(
            wifiSummary = localNet?.let { "${it.deviceIp} (${it.subnetPrefix}.x)" } ?: "Chưa kết nối Wi-Fi",
            onNotice = onNotice,
            onDismiss = { showLogViewer = false }
        )
    }

    val colors = MaterialTheme.colorScheme

    LazyColumn(
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        item {
            Text(
                text = "Cài Đặt Hệ Thống",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = colors.onBackground
            )
            Text(
                text = "CamLAN Viewer v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE}) • Tối đa 16 camera trực tiếp",
                fontSize = 12.sp,
                color = colors.onSurfaceVariant
            )
        }

        // Theme Switcher Card (Light / Dark / System)
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = colors.surface),
                border = BorderStroke(1.dp, colors.outline),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Palette, contentDescription = null, tint = colors.primary, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Giao diện Sáng / Tối", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = colors.onSurface)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AppThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = settings.themeMode == mode,
                                onClick = { onUpdateSettings(settings.copy(themeMode = mode)) },
                                label = { Text(mode.label, fontSize = 12.sp) },
                                leadingIcon = {
                                    when (mode) {
                                        AppThemeMode.DARK -> Icon(Icons.Default.DarkMode, contentDescription = null, modifier = Modifier.size(16.dp))
                                        AppThemeMode.LIGHT -> Icon(Icons.Default.LightMode, contentDescription = null, modifier = Modifier.size(16.dp))
                                        AppThemeMode.SYSTEM -> Icon(Icons.Default.Palette, contentDescription = null, modifier = Modifier.size(16.dp))
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }

        // Current Wi-Fi / LAN Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = colors.surface),
                border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.4f)),
                shape = RoundedCornerShape(14.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(
                            imageVector = Icons.Default.Wifi,
                            contentDescription = null,
                            tint = if (localNet != null) LiveGreen else colors.onSurfaceVariant,
                            modifier = Modifier.size(26.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("Mạng nội bộ Wi-Fi / LAN", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = colors.onSurface)
                            Text(
                                text = if (localNet != null) {
                                    "IP điện thoại: ${localNet.deviceIp} • Dải ${localNet.subnetPrefix}.x"
                                } else {
                                    "Chưa phát hiện kết nối Wi-Fi nội bộ"
                                },
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                color = if (localNet != null) LiveGreen else colors.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(onClick = onRefreshNetwork) {
                        Icon(Icons.Default.Refresh, contentDescription = "Làm mới mạng", tint = colors.primary)
                    }
                }
            }
        }

        // Diagnostic & Error Analysis Log Card
        item {
            val accent = when {
                !lastCrash.isNullOrBlank() -> AlertRed
                errorCount > 0 -> ImouAmber
                else -> LiveGreen
            }
            Card(
                colors = CardDefaults.cardColors(containerColor = colors.surface),
                border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.BugReport, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text("Nhật ký & Phân tích lỗi", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = accent)
                                Text(
                                    text = when {
                                        !lastCrash.isNullOrBlank() -> "Phát hiện 1 lần văng app trước đó • Bấm xem ngay"
                                        errorCount > 0 -> "Ghi nhận $errorCount lỗi kết nối gần đây (${logEntries.size} dòng)"
                                        else -> "Hoạt động ổn định • 0 lỗi (${logEntries.size} dòng)"
                                    },
                                    fontSize = 11.sp,
                                    color = colors.onSurfaceVariant
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = { showLogViewer = true },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Text("Mở Log", fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        // Auto-Update Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = colors.surface),
                border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.45f)),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.SystemUpdate, contentDescription = null, tint = colors.primary, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text("Tự động cập nhật ứng dụng", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = colors.primary)
                            Text("Phiên bản hiện tại: v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})", fontSize = 11.sp, color = colors.onSurfaceVariant)
                        }
                    }

                    SettingToggleRow(
                        title = "Tự động kiểm tra bản mới khi mở app",
                        subtitle = "Hiện thông báo và tải trực tiếp APK khi có phiên bản mới",
                        checked = settings.autoCheckUpdate,
                        onCheckedChange = { onUpdateSettings(settings.copy(autoCheckUpdate = it)) }
                    )

                    OutlinedTextField(
                        value = manifestUrl,
                        onValueChange = {
                            manifestUrl = it
                            onUpdateSettings(settings.copy(updateManifestUrl = it.trim()))
                        },
                        label = { Text("Link kiểm tra cập nhật (version.json / GitHub Releases)", fontSize = 11.sp) },
                        placeholder = { Text("VD: http://192.168.1.100:8080/version.json", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Button(
                        onClick = {
                            onUpdateSettings(settings.copy(updateManifestUrl = manifestUrl.trim()))
                            onCheckForUpdate(manifestUrl.trim())
                        },
                        enabled = updateState !is UpdateUiState.Checking && updateState !is UpdateUiState.Downloading,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (updateState is UpdateUiState.Checking) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = colors.onPrimary)
                            Spacer(Modifier.width(8.dp))
                            Text("Đang kiểm tra bản mới...")
                        } else {
                            Icon(Icons.Default.SystemUpdate, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Kiểm tra cập nhật ngay")
                        }
                    }

                    when (updateState) {
                        is UpdateUiState.UpToDate -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = LiveGreen, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Đang ở phiên bản mới nhất (v${updateState.currentVersion})", fontSize = 12.sp, color = LiveGreen)
                            }
                        }
                        is UpdateUiState.Available -> {
                            OutlinedButton(
                                onClick = { onDownloadUpdate(updateState.release) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Download, contentDescription = null, tint = colors.primary, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Tải bản mới v${updateState.release.versionName}", color = colors.primary)
                            }
                        }
                        is UpdateUiState.Error -> {
                            Row(verticalAlignment = Alignment.Top) {
                                Icon(Icons.Default.Error, contentDescription = null, tint = AlertRed, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(updateState.message, fontSize = 11.sp, color = AlertRed)
                            }
                        }
                        else -> Unit
                    }

                    Text(
                        text = "Hỗ trợ cả link GitHub Releases API (api.github.com/repos/.../releases/latest) lẫn file version.json trên máy tính mạng LAN.",
                        fontSize = 11.sp,
                        color = colors.onSurfaceVariant,
                        lineHeight = 16.sp
                    )
                }
            }
        }

        // General & Stream Stability Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = colors.surface),
                border = BorderStroke(1.dp, colors.outline),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("Hiển thị & Độ ổn định luồng video", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = colors.primary)
                    Spacer(Modifier.height(10.dp))

                    OutlinedTextField(
                        value = systemName,
                        onValueChange = {
                            systemName = it
                            onUpdateSettings(settings.copy(systemName = it.ifBlank { "Camera Wi-Fi / LAN" }))
                        },
                        label = { Text("Tên hiển thị trên đầu app") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(Modifier.height(8.dp))

                    SettingToggleRow(
                        title = "RTSP qua giao thức TCP",
                        subtitle = "Chống vỡ hình, mượt và ổn định hơn trên Wi-Fi",
                        checked = settings.useTcpTransport,
                        onCheckedChange = { onUpdateSettings(settings.copy(useTcpTransport = it)) }
                    )
                    HorizontalDivider(color = colors.outline.copy(alpha = 0.5f))
                    SettingToggleRow(
                        title = "Tự động kết nối lại khi rớt Wi-Fi",
                        subtitle = "Tự động thử lại & đổi luồng chính/phụ khi mất tín hiệu",
                        checked = settings.autoReconnect,
                        onCheckedChange = { onUpdateSettings(settings.copy(autoReconnect = it)) }
                    )
                    HorizontalDivider(color = colors.outline.copy(alpha = 0.5f))
                    SettingToggleRow(
                        title = "Giữ màn hình luôn sáng khi xem",
                        subtitle = "Không tắt màn hình khi đang theo dõi camera",
                        checked = settings.keepScreenOn,
                        onCheckedChange = { onUpdateSettings(settings.copy(keepScreenOn = it)) }
                    )
                    HorizontalDivider(color = colors.outline.copy(alpha = 0.5f))
                    SettingToggleRow(
                        title = "Chế độ Xem thử (Demo UI)",
                        subtitle = "Tắt để xem hình ảnh trực tiếp từ các camera đã gán",
                        checked = settings.demoMode,
                        onCheckedChange = { onUpdateSettings(settings.copy(demoMode = it)) }
                    )
                }
            }
        }

        // Snapshot Folder Info
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = colors.surface),
                border = BorderStroke(1.dp, colors.outline),
                shape = RoundedCornerShape(14.dp)
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.PhotoLibrary, contentDescription = null, tint = colors.primary)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("Thư mục lưu ảnh chụp nhanh", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = colors.onSurface)
                        Text(
                            text = "Pictures/CamLANViewer (Chụp trực tiếp từ khung hình video, hỗ trợ cả Imou & Ezviz)",
                            fontSize = 11.sp,
                            color = colors.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Remote 4G/5G Access Configuration Card (View Away from Home!)
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = colors.surface),
                border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Xem camera từ xa khi không ở nhà (4G/5G)",
                        fontWeight = FontWeight.Bold,
                        color = colors.primary,
                        fontSize = 14.sp
                    )
                    Text(
                        text = when {
                            localNet?.hasVpnTunnel == true -> "Trạng thái: Đã bật VPN (Tailscale/WireGuard) — Xem được mọi IP 192.168.1.x từ xa!"
                            isAwayFromHome -> "Trạng thái: Đang ở ngoài mạng nhà (4G/5G hoặc Wi-Fi khác)."
                            else -> "Trạng thái: Đang ở mạng Wi-Fi nhà (${localNet?.deviceIp ?: "LAN"})."
                        },
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (localNet?.hasVpnTunnel == true || !isAwayFromHome) LiveGreen else ImouAmber
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        RemoteAccessMode.entries.forEach { mode ->
                            FilterChip(
                                selected = settings.remoteAccessMode == mode,
                                onClick = { onUpdateSettings(settings.copy(remoteAccessMode = mode)) },
                                label = { Text(mode.label, fontSize = 11.sp) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    OutlinedTextField(
                        value = remoteHost,
                        onValueChange = {
                            remoteHost = it
                            onUpdateSettings(settings.copy(remoteHost = it.trim()))
                        },
                        label = { Text("Tên miền DDNS / IP tĩnh nhà / Relay Host (nếu dùng DDNS)", fontSize = 11.sp) },
                        placeholder = { Text("VD: nhatoi.ddns.net hoặc 100.x.x.x", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = homeSubnet,
                        onValueChange = {
                            homeSubnet = it
                            onUpdateSettings(settings.copy(homeSubnetPrefix = it.trim()))
                        },
                        label = { Text("Dải mạng Wi-Fi nhà (để tự nhận diện ở nhà / ra ngoài)", fontSize = 11.sp) },
                        placeholder = { Text("192.168.1", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text(
                        text = "• Cách 1 (Nhanh & Dễ nhất - Không mở Port): Cài app Tailscale VPN (miễn phí) trên điện thoại và trên 1 máy tính / TV Box ở nhà (bật Subnet Router 192.168.1.0/24). Ra ngoài bật Tailscale -> mở app là xem đủ 4 cam ngay!\n" +
                            "• Cách 2 (DDNS + Mở Port): Mở port RTSP cho từng camera trên Router nhà (VD: 5541→192.168.1.9, 5542→192.168.1.4, 5543→192.168.1.10, 5544→192.168.1.201), nhập tên miền DDNS ở trên và điền Cổng Từ Xa trong từng camera ở tab Camera.",
                        fontSize = 11.sp,
                        color = colors.onSurfaceVariant,
                        lineHeight = 16.sp
                    )
                }
            }
        }

        item {
            OutlinedButton(
                onClick = onResetDefaults,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Khôi phục danh sách mẫu (2 Imou + 2 Ezviz)")
            }
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, fontWeight = FontWeight.Medium, fontSize = 13.sp, color = colors.onSurface)
            Text(subtitle, fontSize = 11.sp, color = colors.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
