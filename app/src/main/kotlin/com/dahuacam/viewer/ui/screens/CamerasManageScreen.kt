package com.dahuacam.viewer.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dahuacam.viewer.data.RtspUrlBuilder
import com.dahuacam.viewer.model.CameraBrand
import com.dahuacam.viewer.model.CameraChannel
import com.dahuacam.viewer.model.CameraLimits
import com.dahuacam.viewer.model.RtspTestResult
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
fun CamerasManageScreen(
    cameras: List<CameraChannel>,
    isTestingCamera: Boolean,
    rtspTestResult: RtspTestResult?,
    onSaveCamera: (CameraChannel) -> Unit,
    onFill16Slots: () -> Unit,
    onDeleteCamera: (Int) -> Unit,
    onTestCameraRtsp: (CameraChannel, onResolved: (CameraChannel) -> Unit) -> Unit,
    onClearTestResult: () -> Unit,
    onCopiedNotice: (String) -> Unit
) {
    var editingCamera by remember { mutableStateOf<CameraChannel?>(null) }

    editingCamera?.let { cam ->
        EditDirectCameraDialog(
            initial = cam,
            isTesting = isTestingCamera,
            testResult = rtspTestResult,
            onDismiss = {
                onClearTestResult()
                editingCamera = null
            },
            onTest = onTestCameraRtsp,
            onSave = { updated ->
                onSaveCamera(updated)
                onClearTestResult()
                editingCamera = null
            },
            onDelete = {
                onDeleteCamera(cam.id)
                onClearTestResult()
                editingCamera = null
            },
            onCopiedNotice = onCopiedNotice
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Camera Của Tôi (${cameras.size}/${CameraLimits.MAX_CAMERAS})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = colors.onBackground
                    )
                    Text(
                        text = "Hỗ trợ tối đa ${CameraLimits.MAX_CAMERAS} camera • Chạm để sửa hoặc kiểm tra RTSP",
                        fontSize = 12.sp,
                        color = colors.onSurfaceVariant
                    )
                }
            }
        }

        item {
            val canAddMore = cameras.size < CameraLimits.MAX_CAMERAS
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            onClearTestResult()
                            editingCamera = CameraChannel(
                                id = 0,
                                name = "Imou ${cameras.size + 1}",
                                brand = CameraBrand.IMOU,
                                ip = "192.168.1."
                            )
                        },
                        enabled = canAddMore,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Imou", fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = {
                            onClearTestResult()
                            editingCamera = CameraChannel(
                                id = 0,
                                name = "Ezviz ${cameras.size + 1}",
                                brand = CameraBrand.EZVIZ,
                                ip = "192.168.1."
                            )
                        },
                        enabled = canAddMore,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Ezviz", fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = {
                            onClearTestResult()
                            editingCamera = CameraChannel(
                                id = 0,
                                name = "IP Cam ${cameras.size + 1}",
                                brand = CameraBrand.ONVIF,
                                ip = "192.168.1."
                            )
                        },
                        enabled = canAddMore,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("ONVIF", fontSize = 12.sp)
                    }
                }
                if (canAddMore) {
                    OutlinedButton(
                        onClick = onFill16Slots,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Tạo nhanh đủ ${CameraLimits.MAX_CAMERAS} ô camera (xem lưới 2×2 / 3×3 / 4×4)", fontSize = 12.sp)
                    }
                }
            }
        }

        items(cameras, key = { it.id }) { cam ->
            val brandColor = when (cam.brand) {
                CameraBrand.IMOU -> ImouAmber
                CameraBrand.EZVIZ -> EzvizSky
                CameraBrand.ONVIF -> PrimaryCyan
            }
            val isConfigured = cam.ip.isNotBlank() && cam.password.isNotBlank()

            Card(
                colors = CardDefaults.cardColors(containerColor = colors.surface),
                border = BorderStroke(1.dp, colors.outline),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        onClearTestResult()
                        editingCamera = cam
                    }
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
                            .height(50.dp)
                            .background(brandColor, RoundedCornerShape(4.dp))
                    )
                    Spacer(Modifier.width(10.dp))
                    Box(
                        modifier = Modifier
                            .background(brandColor.copy(alpha = 0.16f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = cam.brand.label.uppercase(),
                            fontSize = 10.sp,
                            color = brandColor,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }

                    Spacer(Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(cam.name, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = colors.onSurface)
                        Text(
                            text = "IP: ${cam.ip.ifBlank { "Chưa có IP" }}:${cam.rtspPort}",
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            color = colors.onSurfaceVariant
                        )
                        Text(
                            text = if (isConfigured) "Đã nhập mật khẩu • Sẵn sàng phát trực tiếp" else "Chưa nhập Safety/Verify Code",
                            fontSize = 11.sp,
                            color = if (isConfigured) LiveGreen else ImouAmber
                        )
                    }

                    IconButton(onClick = {
                        onClearTestResult()
                        editingCamera = cam
                    }) {
                        Icon(Icons.Default.Edit, contentDescription = "Chỉnh sửa", tint = colors.primary)
                    }
                }
            }
        }
    }
}

@Composable
private fun EditDirectCameraDialog(
    initial: CameraChannel,
    isTesting: Boolean,
    testResult: RtspTestResult?,
    onDismiss: () -> Unit,
    onTest: (CameraChannel, onResolved: (CameraChannel) -> Unit) -> Unit,
    onSave: (CameraChannel) -> Unit,
    onDelete: () -> Unit,
    onCopiedNotice: (String) -> Unit
) {
    val context = LocalContext.current
    var name by remember { mutableStateOf(initial.name) }
    var brand by remember { mutableStateOf(initial.brand) }
    var ip by remember { mutableStateOf(initial.ip) }
    var rtspPort by remember { mutableStateOf(initial.rtspPort.toString()) }
    var username by remember { mutableStateOf(initial.username) }
    var password by remember { mutableStateOf(initial.password) }
    var mainPath by remember { mutableStateOf(initial.mainRtspPath) }
    var subPath by remember { mutableStateOf(initial.subRtspPath) }
    var customRtsp by remember { mutableStateOf(initial.customMainRtsp) }
    var remotePort by remember { mutableStateOf(if (initial.remoteRtspPort > 0) initial.remoteRtspPort.toString() else "") }
    var remoteStreamUrl by remember { mutableStateOf(initial.remoteStreamUrl) }
    var enabled by remember { mutableStateOf(initial.enabled) }
    var passwordVisible by remember { mutableStateOf(false) }

    val draft = CameraChannel(
        id = initial.id,
        name = name.ifBlank { "${brand.label} ${ip.substringAfterLast(".")}" },
        brand = brand,
        ip = ip.trim(),
        rtspPort = (rtspPort.toIntOrNull() ?: 554).coerceIn(1, 65535),
        httpPort = initial.httpPort,
        username = username.trim().ifBlank { "admin" },
        password = password,
        mainRtspPath = mainPath.trim().ifBlank { brand.defaultMainPath },
        subRtspPath = subPath.trim().ifBlank { brand.defaultSubPath },
        customMainRtsp = customRtsp.trim(),
        customSubRtsp = initial.customSubRtsp,
        remoteRtspPort = remotePort.toIntOrNull()?.coerceIn(1, 65535) ?: 0,
        remoteStreamUrl = remoteStreamUrl.trim(),
        modelInfo = initial.modelInfo,
        ptzSupported = brand != CameraBrand.EZVIZ,
        enabled = enabled
    )

    val liveUrl = RtspUrlBuilder.buildLiveUrl(draft, highQuality = true)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (initial.id == 0) "Thêm Camera Trực Tiếp" else "Chỉnh Sửa Camera",
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp
                )
                if (initial.id != 0) {
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Default.Delete, contentDescription = "Xóa", tint = AlertRed)
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Tên vị trí camera") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Hãng camera:", fontSize = 12.sp, color = TextSecondary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CameraBrand.entries.forEach { b ->
                        FilterChip(
                            selected = brand == b,
                            onClick = {
                                brand = b
                                mainPath = b.defaultMainPath
                                subPath = b.defaultSubPath
                            },
                            label = { Text(b.label, fontSize = 12.sp) }
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = ip,
                        onValueChange = { ip = it },
                        label = { Text("IP Camera") },
                        singleLine = true,
                        modifier = Modifier.weight(0.68f)
                    )
                    OutlinedTextField(
                        value = rtspPort,
                        onValueChange = { rtspPort = it.filter(Char::isDigit) },
                        label = { Text("Cổng") },
                        singleLine = true,
                        modifier = Modifier.weight(0.32f)
                    )
                }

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
                                contentDescription = "Hiện/ẩn"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedButton(
                    onClick = {
                        onTest(draft) { resolved ->
                            mainPath = resolved.mainRtspPath
                            subPath = resolved.subRtspPath
                        }
                    },
                    enabled = !isTesting && ip.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (isTesting) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.NetworkCheck, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text("Kiểm tra & Tự dò đường dẫn RTSP", fontSize = 12.sp)
                }

                if (testResult != null) {
                    val color = if (testResult.success) LiveGreen else AlertRed
                    Card(
                        colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.14f)),
                        border = BorderStroke(1.dp, color.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.Top) {
                            Icon(
                                imageVector = if (testResult.success) Icons.Default.CheckCircle else Icons.Default.Error,
                                contentDescription = null,
                                tint = color,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(testResult.message, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface, lineHeight = 16.sp)
                        }
                    }
                }

                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Link RTSP đang dùng:", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            IconButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.setPrimaryClip(ClipData.newPlainText("RTSP URL", liveUrl))
                                    onCopiedNotice("Đã copy đường dẫn RTSP của ${draft.name}")
                                },
                                modifier = Modifier.size(26.dp)
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = "Copy", modifier = Modifier.size(15.dp))
                            }
                        }
                        Text(
                            text = RtspUrlBuilder.redactUrl(liveUrl),
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                OutlinedTextField(
                    value = customRtsp,
                    onValueChange = { customRtsp = it },
                    label = { Text("RTSP LAN tùy chỉnh (để trống nếu tự động)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = remotePort,
                    onValueChange = { remotePort = it.filter(Char::isDigit) },
                    label = { Text("Cổng RTSP từ xa (DDNS, VD: 5541)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = remoteStreamUrl,
                    onValueChange = { remoteStreamUrl = it },
                    label = { Text("Hoặc link xem từ xa riêng (go2rtc / Relay)") },
                    placeholder = { Text("rtsp://... hoặc https://...", fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Hiển thị trên màn hình chính", fontSize = 13.sp)
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(draft) }) {
                Text("Lưu camera")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Hủy") }
        }
    )
}
