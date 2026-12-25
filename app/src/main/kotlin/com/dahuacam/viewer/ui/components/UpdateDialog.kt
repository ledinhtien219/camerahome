package com.dahuacam.viewer.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dahuacam.viewer.BuildConfig
import com.dahuacam.viewer.model.UpdateReleaseInfo
import com.dahuacam.viewer.model.UpdateUiState
import com.dahuacam.viewer.ui.theme.AlertRed
import com.dahuacam.viewer.ui.theme.ImouAmber
import com.dahuacam.viewer.ui.theme.LiveGreen
import com.dahuacam.viewer.ui.theme.PrimaryCyan
import com.dahuacam.viewer.ui.theme.TextSecondary
import java.util.Locale

@Composable
fun AutoUpdateDialog(
    state: UpdateUiState,
    onStartDownload: (UpdateReleaseInfo) -> Unit,
    onInstallApk: (String) -> Unit,
    onOpenPermissionSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    when (state) {
        is UpdateUiState.Available -> {
            val rel = state.release
            AlertDialog(
                onDismissRequest = { if (!rel.mandatory) onDismiss() },
                icon = {
                    Icon(
                        imageVector = Icons.Default.SystemUpdate,
                        contentDescription = null,
                        tint = PrimaryCyan,
                        modifier = Modifier.size(32.dp)
                    )
                },
                title = {
                    Text(
                        text = "Có bản cập nhật mới v${rel.versionName}",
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
                        Text(
                            text = "Phiên bản hiện tại: v${BuildConfig.VERSION_NAME} → Mới: v${rel.versionName}",
                            fontSize = 12.sp,
                            color = PrimaryCyan,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (rel.changelog.isNotBlank()) {
                            Text(
                                text = "Thay đổi trong bản này:",
                                fontSize = 12.sp,
                                color = TextSecondary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = rel.changelog,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                lineHeight = 18.sp
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = { onStartDownload(rel) }) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Tải & Cập nhật ngay")
                    }
                },
                dismissButton = {
                    if (!rel.mandatory) {
                        TextButton(onClick = onDismiss) { Text("Để sau") }
                    }
                }
            )
        }

        is UpdateUiState.Downloading -> {
            AlertDialog(
                onDismissRequest = {},
                icon = {
                    Icon(Icons.Default.Download, contentDescription = null, tint = PrimaryCyan, modifier = Modifier.size(30.dp))
                },
                title = {
                    Text("Đang tải v${state.release.versionName}...", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                },
                text = {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        if (state.totalMb > 0f) {
                            LinearProgressIndicator(
                                progress = { state.progress },
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            val sizeText = if (state.totalMb > 0f) {
                                String.format(Locale.US, "%.1f / %.1f MB", state.downloadedMb, state.totalMb)
                            } else {
                                String.format(Locale.US, "%.1f MB", state.downloadedMb)
                            }
                            Text(sizeText, fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = TextSecondary)
                            Text(
                                text = "${(state.progress * 100).toInt()}%",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = PrimaryCyan
                            )
                        }
                    }
                },
                confirmButton = {}
            )
        }

        is UpdateUiState.ReadyToInstall -> {
            AlertDialog(
                onDismissRequest = { if (!state.release.mandatory) onDismiss() },
                icon = {
                    Icon(
                        imageVector = if (state.needsInstallPermission) Icons.Default.Security else Icons.Default.SystemUpdate,
                        contentDescription = null,
                        tint = if (state.needsInstallPermission) ImouAmber else LiveGreen,
                        modifier = Modifier.size(30.dp)
                    )
                },
                title = {
                    Text(
                        text = if (state.needsInstallPermission) "Cần cấp quyền cài đặt APK" else "Đã tải xong v${state.release.versionName}",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                },
                text = {
                    Text(
                        text = if (state.needsInstallPermission) {
                            "Android yêu cầu bật 'Cho phép cài đặt ứng dụng không rõ nguồn gốc' cho CamLAN Viewer. Bấm nút bên dưới để bật rồi quay lại bấm 'Cài đặt ngay'."
                        } else {
                            "Bản cập nhật đã tải xuống và xác thực an toàn. Bấm 'Cài đặt ngay' để nâng cấp ứng dụng (không mất danh sách camera đã lưu)."
                        },
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                },
                confirmButton = {
                    Button(onClick = { onInstallApk(state.apkFilePath) }) {
                        Text("Cài đặt ngay")
                    }
                },
                dismissButton = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (state.needsInstallPermission) {
                            TextButton(onClick = onOpenPermissionSettings) {
                                Text("Mở Cài đặt quyền", color = ImouAmber)
                            }
                        }
                        if (!state.release.mandatory) {
                            TextButton(onClick = onDismiss) { Text("Đóng") }
                        }
                    }
                }
            )
        }

        is UpdateUiState.Error -> {
            AlertDialog(
                onDismissRequest = onDismiss,
                icon = {
                    Icon(Icons.Default.Error, contentDescription = null, tint = AlertRed, modifier = Modifier.size(28.dp))
                },
                title = { Text("Lỗi cập nhật", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
                text = { Text(state.message, fontSize = 13.sp) },
                confirmButton = {
                    TextButton(onClick = onDismiss) { Text("Đóng") }
                }
            )
        }

        else -> Unit
    }
}
