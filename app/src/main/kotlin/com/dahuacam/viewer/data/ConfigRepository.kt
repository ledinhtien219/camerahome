package com.dahuacam.viewer.data

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.dahuacam.viewer.model.AppSettings
import com.dahuacam.viewer.model.CameraBrand
import com.dahuacam.viewer.model.CameraChannel
import com.dahuacam.viewer.model.UpdateDefaults
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ConfigRepository(private val context: Context) {

    private val prefs = context.getSharedPreferences("camlan_direct_prefs", Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun loadSettings(): AppSettings {
        val raw = prefs.getString(KEY_SETTINGS, null) ?: return AppSettings()
        val loaded = runCatching { json.decodeFromString<AppSettings>(raw) }.getOrDefault(AppSettings())
        return if (loaded.updateManifestUrl.isBlank()) {
            loaded.copy(updateManifestUrl = UpdateDefaults.DEFAULT_MANIFEST_URL)
        } else {
            loaded
        }
    }

    fun saveSettings(settings: AppSettings) {
        prefs.edit().putString(KEY_SETTINGS, json.encodeToString(settings)).apply()
    }

    fun loadCameras(): List<CameraChannel> {
        val raw = prefs.getString(KEY_CAMERAS, null) ?: return defaultCameras()
        return runCatching { json.decodeFromString<List<CameraChannel>>(raw) }
            .getOrDefault(defaultCameras())
            .ifEmpty { defaultCameras() }
    }

    fun saveCameras(cameras: List<CameraChannel>) {
        prefs.edit().putString(KEY_CAMERAS, json.encodeToString(cameras)).apply()
    }

    fun defaultCameras(): List<CameraChannel> = listOf(
        CameraChannel(
            id = 1,
            name = "Imou 1 - Cổng trước",
            brand = CameraBrand.IMOU,
            ip = "192.168.1.111",
            ptzSupported = true
        ),
        CameraChannel(
            id = 2,
            name = "Imou 2 - Sân trước",
            brand = CameraBrand.IMOU,
            ip = "192.168.1.112",
            ptzSupported = true
        ),
        CameraChannel(
            id = 3,
            name = "Ezviz 1 - Phòng khách",
            brand = CameraBrand.EZVIZ,
            ip = "192.168.1.113",
            ptzSupported = false
        ),
        CameraChannel(
            id = 4,
            name = "Ezviz 2 - Sân sau",
            brand = CameraBrand.EZVIZ,
            ip = "192.168.1.114",
            ptzSupported = false
        )
    )

    fun saveBitmapToGallery(bitmap: Bitmap, cameraName: String): Result<String> {
        return try {
            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val safeName = cameraName.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(24)
            val filename = "CamLAN_${safeName}_$timestamp.jpg"

            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, filename)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/CamLANViewer")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return Result.failure(Exception("Không thể tạo file ảnh trong Thư viện."))

            resolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            Result.success("Đã lưu ảnh chụp vào Pictures/CamLANViewer/$filename")
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    companion object {
        private const val KEY_SETTINGS = "app_settings_v2"
        private const val KEY_CAMERAS = "direct_cameras_v2"
    }
}
