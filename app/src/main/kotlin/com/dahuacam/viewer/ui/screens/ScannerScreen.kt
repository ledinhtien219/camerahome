package com.dahuacam.viewer.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dahuacam.viewer.model.CameraBrand
import com.dahuacam.viewer.model.CameraChannel
import com.dahuacam.viewer.model.CameraLimits
import com.dahuacam.viewer.model.DiscoveredDevice
import com.dahuacam.viewer.model.RtspTestResult
import com.dahuacam.viewer.network.LanScanner
import com.dahuacam.viewer.ui.theme.AlertRed
import com.dahuacam.viewer.ui.theme.BgDark
import com.dahuacam.viewer.ui.theme.EzvizSky
import com.dahuacam.viewer.ui.theme.ImouAmber
import com.dahuacam.viewer.ui.theme.LiveGreen
import com.dahuacam.viewer.ui.theme.OutlineDark
import com.dahuacam.viewer.ui.theme.PrimaryCyan
import com.dahuacam.viewer.ui.theme.SurfaceDark
import com.dahuacam.viewer.ui.theme.SurfaceVariantDark
import com.dahuacam.viewer.ui.theme.TextSecondary

@Composable
fun ScannerScreen(
    localNet: LanScanner.LocalNetworkInfo?,
    existingCameras: List<CameraChannel>,
    isScanning: Boolean,
    scanProgress: Float,
    scanPhaseLabel: String,
    discoveredDevices: List<DiscoveredDevice>,
    isTestingCamera: Boolean,
    rtspTestResult: RtspTestResult?,
    onRefreshNetwork: () -> Unit,
    onStartScan: (customSubnet: String) -> Unit,
    onTestCameraRtsp: (CameraChannel, onResolved: (CameraChannel) -> Unit) -> Unit,
    onClearRtspTest: () -> Unit,
    onConfirmPairDevice: (
        device: DiscoveredDevice,
        name: String,
        brand: CameraBrand,
        username: String,
        password: String,
        mainPath: String,
        subPath: String
    ) -> Unit
) {
    var customSubnet by remember { mutableStateOf("") }
    var pairingDevice by remember { mutableStateOf<DiscoveredDevice?>(null) }
    var showGuide by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        onRefreshNetwork()
    }

    pairingDevice?.let { dev ->
        QuickPairCameraDialog(
            device = dev,
            isTesting = isTestingCamera,
            testResult = rtspTestResult,
            onTest = { draftCam, onResolved -> onTestCameraRtsp(draftCam, onResolved) },
            onDismiss = {
                onClearRtspTest()
                pairingDevice = null
            },
            onSave = { updatedIp, name, brand, user, pass, mainPath, subPath ->
                onConfirmPairDevice(dev.copy(ip = updatedIp), name, brand, user, pass, mainPath, subPath)
                onClearRtspTest()
                pairingDevice = null
            }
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
                text = "Quét Camera Qua Wi-Fi / LAN (${existingCameras.size}/${CameraLimits.MAX_CAMERAS})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = colors.onBackground
            )
            Text(
                text = "Tự động phát hiện Imou, Ezviz (SADP) & Camera ONVIF — hỗ trợ tối đa ${CameraLimits.MAX_CAMERAS} camera",
                fontSize = 12.sp,
                color = colors.onSurfaceVariant
            )
        }

        // Radar Scanner Hero Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = colors.surface),
                border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.4f)),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    RadarVisualBadge(isScanning = isScanning)

                    Spacer(Modifier.height(10.dp))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Wifi,
                            contentDescription = null,
                            tint = if (localNet != null) LiveGreen else AlertRed,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (localNet != null) {
                                "Wi-Fi hiện tại: ${localNet.deviceIp} (Dải ${localNet.subnetPrefix}.x)"
                            } else {
                                "Chưa kết nối Wi-Fi nội bộ"
                            },
                            fontSize = 12.sp,
                            color = if (localNet != null) LiveGreen else AlertRed,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    OutlinedTextField(
                        value = customSubnet,
                        onValueChange = { customSubnet = it },
                        label = { Text("Dải mạng tùy chọn (để trống = tự nhận)", fontSize = 12.sp) },
                        placeholder = { Text(localNet?.subnetPrefix ?: "192.168.1") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { onStartScan(customSubnet) },
                            enabled = !isScanning,
                            modifier = Modifier.weight(1.3f)
                        ) {
                            Icon(Icons.Default.Radar, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (isScanning) "Đang quét..." else "Quét Wi-Fi / LAN", fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = {
                                onClearRtspTest()
                                pairingDevice = DiscoveredDevice(
                                    ip = "${localNet?.subnetPrefix ?: "192.168.1"}.",
                                    discoveryMethod = "Nhập tay",
                                    guessedType = "Thêm thủ công bằng IP",
                                    suggestedBrand = CameraBrand.IMOU
                                )
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Nhập IP tay", fontSize = 12.sp)
                        }
                    }

                    if (isScanning || scanPhaseLabel.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        if (isScanning) {
                            LinearProgressIndicator(
                                progress = { scanProgress },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(4.dp))
                        }
                        Text(
                            text = scanPhaseLabel,
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }
                }
            }
        }

        // Collapsible Imou & Ezviz Wi-Fi Direct Prep Guide
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = colors.surface),
                border = BorderStroke(1.dp, colors.outline),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showGuide = !showGuide }
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Lưu ý quan trọng để kết nối Imou & Ezviz trực tiếp",
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = colors.primary,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = if (showGuide) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = null,
                            tint = colors.primary
                        )
                    }
                    if (showGuide) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "• Điện thoại và 4 camera phải kết nối chung một mạng Wi-Fi / LAN.\n" +
                                "• 2 camera Imou: Tài khoản 'admin', mật khẩu là mã Safety Code (in dưới đế cam, viết HOA).\n" +
                                "• 2 camera Ezviz: Mở app Ezviz -> Cài đặt camera -> bật 'Xem trực tiếp trong mạng LAN (LAN Live View)' và TẮT 'Mã hóa hình ảnh'. Tài khoản 'admin', mật khẩu là mã Verification Code (6 ký tự viết HOA trên tem cam).\n" +
                                "• Nên cố định IP (DHCP Reservation) trên Router Wi-Fi để camera không đổi IP sau khi mất điện.",
                            fontSize = 12.sp,
                            color = colors.onSurfaceVariant,
                            lineHeight = 18.sp
                        )
                    }
                }
            }
        }

        // Discovered Devices Results
        if (discoveredDevices.isNotEmpty()) {
            item {
                Text(
                    text = "Thiết bị tìm thấy (${discoveredDevices.size})",
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
            }

            items(discoveredDevices, key = { it.ip }) { dev ->
                val brandColor = when (dev.suggestedBrand) {
                    CameraBrand.IMOU -> ImouAmber
                    CameraBrand.EZVIZ -> EzvizSky
                    CameraBrand.ONVIF -> PrimaryCyan
                }
                val alreadySaved = existingCameras.any { it.ip.equals(dev.ip, ignoreCase = true) && it.password.isNotBlank() }

                Card(
                    colors = CardDefaults.cardColors(containerColor = colors.surface),
                    border = BorderStroke(1.dp, brandColor.copy(alpha = 0.45f)),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .width(4.dp)
                                .height(48.dp)
                                .background(brandColor, RoundedCornerShape(4.dp))
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = dev.ip,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 15.sp,
                                    color = colors.onSurface
                                )
                                Spacer(Modifier.width(8.dp))
                                Surface(
                                    color = brandColor.copy(alpha = 0.18f),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = dev.suggestedBrand.label.uppercase(),
                                        color = brandColor,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Text(
                                text = dev.guessedType,
                                fontSize = 12.sp,
                                color = colors.onSurface
                            )
                            Text(
                                text = "${dev.discoveryMethod} • Cổng: ${dev.openPorts.joinToString(", ")}",
                                fontSize = 11.sp,
                                color = colors.onSurfaceVariant
                            )
                        }

                        Button(
                            onClick = {
                                onClearRtspTest()
                                pairingDevice = dev
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = if (alreadySaved) Icons.Default.CheckCircle else Icons.Default.Link,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (alreadySaved) "Cập nhật" else "Kết nối", fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RadarVisualBadge(isScanning: Boolean) {
    val transition = rememberInfiniteTransition(label = "radar")
    val ring1 by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1500, easing = LinearEasing), RepeatMode.Restart),
        label = "ring1"
    )
    val ring2 by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1500, delayMillis = 750, easing = LinearEasing), RepeatMode.Restart),
        label = "ring2"
    )

    Box(
        modifier = Modifier.size(72.dp),
        contentAlignment = Alignment.Center
    ) {
        if (isScanning) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val maxR = size.minDimension / 2f
                drawCircle(
                    color = PrimaryCyan.copy(alpha = (1f - ring1) * 0.6f),
                    radius = maxR * ring1,
                    style = Stroke(width = 3f)
                )
                drawCircle(
                    color = PrimaryCyan.copy(alpha = (1f - ring2) * 0.6f),
                    radius = maxR * ring2,
                    style = Stroke(width = 3f)
                )
            }
        }
        Box(
            modifier = Modifier
                .size(48.dp)
                .background(PrimaryCyan.copy(alpha = 0.16f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Radar,
                contentDescription = null,
                tint = PrimaryCyan,
                modifier = Modifier.size(28.dp)
            )
        }
    }
}

@Composable
private fun QuickPairCameraDialog(
    device: DiscoveredDevice,
    isTesting: Boolean,
    testResult: RtspTestResult?,
    onTest: (CameraChannel, onResolved: (CameraChannel) -> Unit) -> Unit,
    onDismiss: () -> Unit,
    onSave: (ip: String, name: String, brand: CameraBrand, user: String, pass: String, mainPath: String, subPath: String) -> Unit
) {
    var ip by remember { mutableStateOf(device.ip) }
    var brand by remember { mutableStateOf(device.suggestedBrand) }
    var name by remember {
        mutableStateOf(
            if (device.modelName.isNotBlank()) "${device.suggestedBrand.label} ${device.modelName}"
            else "${device.suggestedBrand.label} ${device.ip.substringAfterLast(".")}"
        )
    }
    var username by remember { mutableStateOf("admin") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(true) }
    var resolvedMainPath by remember { mutableStateOf(device.suggestedBrand.defaultMainPath) }
    var resolvedSubPath by remember { mutableStateOf(device.suggestedBrand.defaultSubPath) }

    val draft = CameraChannel(
        id = 0,
        name = name,
        brand = brand,
        ip = ip.trim(),
        username = username.trim().ifBlank { "admin" },
        password = password.trim(),
        mainRtspPath = resolvedMainPath,
        subRtspPath = resolvedSubPath
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Kết nối trực tiếp Camera",
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = ip,
                    onValueChange = { ip = it },
                    label = { Text("Địa chỉ IP Camera") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Chọn hãng camera:", fontSize = 12.sp, color = TextSecondary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CameraBrand.entries.forEach { b ->
                        FilterChip(
                            selected = brand == b,
                            onClick = {
                                brand = b
                                resolvedMainPath = b.defaultMainPath
                                resolvedSubPath = b.defaultSubPath
                            },
                            label = { Text(b.label, fontSize = 12.sp) }
                        )
                    }
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Tên vị trí (VD: Cổng trước)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("Tài khoản (mặc định: admin)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(brand.passwordHint, fontSize = 12.sp) },
                    singleLine = true,
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { passwordVisible = !passwordVisible }) {
                            Icon(
                                imageVector = if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = "Hiện/ẩn mật khẩu"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedButton(
                    onClick = {
                        onTest(draft) { resolved ->
                            resolvedMainPath = resolved.mainRtspPath
                            resolvedSubPath = resolved.subRtspPath
                        }
                    },
                    enabled = !isTesting && ip.trim().count { it == '.' } == 3,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (isTesting) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.NetworkCheck, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text("Kiểm tra luồng RTSP trực tiếp", fontSize = 12.sp)
                }

                if (testResult != null) {
                    val color = if (testResult.success) LiveGreen else AlertRed
                    Card(
                        colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.14f)),
                        border = BorderStroke(1.dp, color.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = if (testResult.success) Icons.Default.CheckCircle else Icons.Default.Error,
                                contentDescription = null,
                                tint = color,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = testResult.message,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                lineHeight = 16.sp
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanIp = ip.trim()
                    onSave(
                        cleanIp,
                        name.ifBlank { "${brand.label} ${cleanIp.substringAfterLast(".")}" },
                        brand,
                        username.trim().ifBlank { "admin" },
                        password.trim(),
                        resolvedMainPath,
                        resolvedSubPath
                    )
                },
                enabled = ip.trim().count { it == '.' } == 3
            ) {
                Text("Thêm vào màn hình xem")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Hủy") }
        }
    )
}
