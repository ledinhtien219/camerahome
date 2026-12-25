package com.dahuacam.viewer.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dahuacam.viewer.logging.AppLogger
import com.dahuacam.viewer.logging.LogLevel
import com.dahuacam.viewer.ui.theme.AlertRed
import com.dahuacam.viewer.ui.theme.BgDark
import com.dahuacam.viewer.ui.theme.ImouAmber
import com.dahuacam.viewer.ui.theme.LiveGreen
import com.dahuacam.viewer.ui.theme.OutlineDark
import com.dahuacam.viewer.ui.theme.PrimaryCyan
import com.dahuacam.viewer.ui.theme.SurfaceDark
import com.dahuacam.viewer.ui.theme.SurfaceVariantDark
import com.dahuacam.viewer.ui.theme.TextSecondary

private enum class LogFilter(val label: String) {
    ALL("Tất cả"),
    ERRORS("Lỗi"),
    RTSP("RTSP / Player"),
    SCAN("Quét LAN"),
    UPDATE("Cập nhật")
}

@Composable
fun DiagnosticLogDialog(
    wifiSummary: String,
    onNotice: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val entries by AppLogger.entries.collectAsState()
    val lastCrash by AppLogger.lastCrashReport.collectAsState()
    var filter by remember { mutableStateOf(LogFilter.ALL) }

    val hints = remember(entries, lastCrash) {
        AppLogger.analyzeDiagnostics(entries, lastCrash)
    }

    val filtered = remember(entries, filter) {
        when (filter) {
            LogFilter.ALL -> entries
            LogFilter.ERRORS -> entries.filter { it.level == LogLevel.ERROR || it.level == LogLevel.CRASH || it.level == LogLevel.WARN }
            LogFilter.RTSP -> entries.filter { it.category == "RTSP" || it.category == "PLAYER" || it.category == "PTZ" }
            LogFilter.SCAN -> entries.filter { it.category == "SCAN" }
            LogFilter.UPDATE -> entries.filter { it.category == "UPDATE" }
        }
    }

    val colors = MaterialTheme.colorScheme
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = colors.background,
            border = BorderStroke(1.dp, colors.outline),
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.90f)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.surface)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.BugReport, contentDescription = null, tint = colors.primary, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text("Nhật Ký & Phân Tích Lỗi", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = colors.onSurface)
                            Text("${entries.size} dòng • Tự ẩn mật khẩu an toàn", fontSize = 11.sp, color = colors.onSurfaceVariant)
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Đóng")
                    }
                }

                HorizontalDivider(color = colors.outline)

                // Auto-Diagnosis Section
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    hints.take(3).forEach { hint ->
                        val color = when (hint.severity) {
                            LogLevel.CRASH, LogLevel.ERROR -> AlertRed
                            LogLevel.WARN -> ImouAmber
                            LogLevel.INFO -> LiveGreen
                        }
                        val icon = when (hint.severity) {
                            LogLevel.CRASH, LogLevel.ERROR -> Icons.Default.Error
                            LogLevel.WARN -> Icons.Default.Warning
                            LogLevel.INFO -> Icons.Default.CheckCircle
                        }
                        Card(
                            colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.12f)),
                            border = BorderStroke(1.dp, color.copy(alpha = 0.45f)),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Column {
                                    Text(hint.title, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = color)
                                    Text(hint.suggestion, fontSize = 11.sp, color = colors.onSurface, lineHeight = 15.sp)
                                }
                            }
                        }
                    }
                }

                // Filter Chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    LogFilter.entries.forEach { f ->
                        FilterChip(
                            selected = filter == f,
                            onClick = { filter = f },
                            label = { Text(f.label, fontSize = 11.sp) }
                        )
                    }
                }

                // Log Feed List
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    if (!lastCrash.isNullOrBlank()) {
                        item {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = AlertRed.copy(alpha = 0.14f)),
                                border = BorderStroke(1.dp, AlertRed.copy(alpha = 0.6f)),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text("CHI TIẾT LẦN VĂNG APP GẦN NHẤT:", fontWeight = FontWeight.Bold, fontSize = 11.sp, color = AlertRed)
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = lastCrash!!.take(1200),
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = colors.onSurface,
                                        lineHeight = 13.sp
                                    )
                                }
                            }
                        }
                    }

                    if (filtered.isEmpty()) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("Chưa có dòng nhật ký nào trong mục này.", fontSize = 12.sp, color = TextSecondary)
                            }
                        }
                    } else {
                        items(filtered, key = { it.id }) { entry ->
                            val badgeColor = when (entry.level) {
                                LogLevel.CRASH, LogLevel.ERROR -> AlertRed
                                LogLevel.WARN -> ImouAmber
                                LogLevel.INFO -> PrimaryCyan
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(colors.surfaceVariant, RoundedCornerShape(8.dp))
                                    .padding(8.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Box(
                                    modifier = Modifier
                                        .background(badgeColor.copy(alpha = 0.18f), RoundedCornerShape(4.dp))
                                        .padding(horizontal = 5.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = entry.category,
                                        color = badgeColor,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${entry.timestamp} • ${entry.level.tag}",
                                        fontSize = 9.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = colors.onSurfaceVariant
                                    )
                                    Text(
                                        text = entry.message,
                                        fontSize = 11.sp,
                                        color = colors.onSurface,
                                        lineHeight = 15.sp
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = colors.outline)

                // Footer Actions: Copy | Share | Clear
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.surface)
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            val report = AppLogger.buildExportReport(wifiSummary)
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("CamLAN Diagnostic Log", report))
                            onNotice("Đã copy toàn bộ nhật ký phân tích lỗi!")
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Copy Log", fontSize = 12.sp)
                    }

                    OutlinedButton(
                        onClick = {
                            val report = AppLogger.buildExportReport(wifiSummary)
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "CamLAN Viewer Diagnostic Log")
                                putExtra(Intent.EXTRA_TEXT, report)
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            runCatching {
                                context.startActivity(Intent.createChooser(intent, "Gửi nhật ký lỗi qua"))
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Chia sẻ", fontSize = 12.sp)
                    }

                    OutlinedButton(
                        onClick = {
                            AppLogger.clearAll()
                            onNotice("Đã xóa sạch nhật ký cũ.")
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.DeleteSweep, contentDescription = "Xóa", tint = AlertRed, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}
