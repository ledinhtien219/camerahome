package com.dahuacam.viewer

import com.dahuacam.viewer.data.RtspUrlBuilder
import com.dahuacam.viewer.logging.AppLogger
import com.dahuacam.viewer.logging.LogEntry
import com.dahuacam.viewer.logging.LogLevel
import com.dahuacam.viewer.model.AppSettings
import com.dahuacam.viewer.model.CameraBrand
import com.dahuacam.viewer.model.CameraChannel
import com.dahuacam.viewer.model.CameraLimits
import com.dahuacam.viewer.model.GridLayoutMode
import com.dahuacam.viewer.model.RemoteAccessMode
import com.dahuacam.viewer.network.AppUpdaterClient
import com.dahuacam.viewer.network.DirectCameraClient
import com.dahuacam.viewer.network.LanScanner
import com.dahuacam.viewer.network.TailscaleTunnelManager
import com.dahuacam.viewer.network.TwoWayAudioManager
import com.dahuacam.viewer.ui.components.RtspLoadControlFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RtspAndCgiUnitTest {

    @Test
    fun buildLiveUrl_imou_encodesSpecialSafetyCodeAndMainSubStreams() {
        val imou = CameraChannel(
            id = 1,
            name = "Imou 1",
            brand = CameraBrand.IMOU,
            ip = "192.168.1.111",
            username = "admin",
            password = "L2A@B#12"
        )
        assertEquals(
            "rtsp://admin:L2A%40B%2312@192.168.1.111:554/cam/realmonitor?channel=1&subtype=0",
            RtspUrlBuilder.buildLiveUrl(imou, highQuality = true)
        )
        assertEquals(
            "rtsp://admin:L2A%40B%2312@192.168.1.111:554/cam/realmonitor?channel=1&subtype=1",
            RtspUrlBuilder.buildLiveUrl(imou, highQuality = false)
        )
    }

    @Test
    fun buildLiveUrl_ezviz_generatesMainAndSubStreams() {
        val ezviz = CameraChannel(
            id = 3,
            name = "Ezviz 1",
            brand = CameraBrand.EZVIZ,
            ip = "192.168.1.113",
            username = "admin",
            password = "ABCDEF"
        )
        assertEquals(
            "rtsp://admin:ABCDEF@192.168.1.113:554/h264_stream",
            RtspUrlBuilder.buildLiveUrl(ezviz, highQuality = true)
        )
        assertEquals(
            "rtsp://admin:ABCDEF@192.168.1.113:554/h264/ch1/sub/av_stream",
            RtspUrlBuilder.buildLiveUrl(ezviz, highQuality = false)
        )
    }

    @Test
    fun buildLiveUrl_customRtspOverrideTakesPrecedence() {
        val cam = CameraChannel(
            id = 4,
            name = "Custom Ezviz",
            brand = CameraBrand.EZVIZ,
            ip = "192.168.1.114",
            password = "XYZ123",
            customMainRtsp = "rtsp://admin:XYZ123@192.168.1.114:554/Streaming/Channels/101"
        )
        assertEquals(
            "rtsp://admin:XYZ123@192.168.1.114:554/Streaming/Channels/101",
            RtspUrlBuilder.buildLiveUrl(cam, highQuality = true)
        )
    }

    @Test
    fun redactUrl_hidesPassword() {
        val redacted = RtspUrlBuilder.redactUrl("rtsp://admin:SECRET123@192.168.1.113:554/h264_stream")
        assertEquals("rtsp://admin:****@192.168.1.113:554/h264_stream", redacted)
    }

    @Test
    fun digestAuthHeader_generatesValidRfc2617Response() {
        val client = DirectCameraClient()
        val header = client.buildDigestAuthHeader(
            authHeader = """Digest realm="Login to Cam", nonce="1234567890", qop="auth"""",
            username = "admin",
            password = "ABCDEF",
            method = "DESCRIBE",
            uri = "rtsp://192.168.1.113:554/h264_stream"
        )
        assertNotNull(header)
        assertTrue(header!!.contains("""username="admin""""))
        assertTrue(header.contains("""realm="Login to Cam""""))
        assertTrue(header.contains("response=\""))
    }

    @Test
    fun cameraLimitsAndGridLayouts_supportUpTo16Cameras() {
        assertEquals(16, CameraLimits.MAX_CAMERAS)
        assertEquals(4, GridLayoutMode.GRID_2X2.pageSize)
        assertEquals(9, GridLayoutMode.GRID_3X3.pageSize)
        assertEquals(16, GridLayoutMode.GRID_4X4.pageSize)
    }

    @Test
    fun rtspLoadControlFactory_buildsWithoutIllegalArgumentException() {
        val control = RtspLoadControlFactory.create()
        assertNotNull(control)
        assertTrue(RtspLoadControlFactory.MIN_BUFFER_MS >= RtspLoadControlFactory.BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS)
        assertTrue(RtspLoadControlFactory.MIN_BUFFER_MS >= RtspLoadControlFactory.BUFFER_FOR_PLAYBACK_MS)
        assertTrue(RtspLoadControlFactory.MAX_BUFFER_MS >= RtspLoadControlFactory.MIN_BUFFER_MS)
    }

    @Test
    fun updaterClient_parsesCustomManifestAndGitHubRelease() {
        val updater = AppUpdaterClient()

        val customJson = """
            {
              "versionCode": 8,
              "versionName": "2.3.0",
              "apkUrl": "http://192.168.1.100:8080/app.apk",
              "changelog": "Fix bug",
              "mandatory": false
            }
        """.trimIndent()
        val parsedCustom = updater.parseReleaseJson(customJson)
        assertNotNull(parsedCustom)
        assertEquals(8, parsedCustom!!.versionCode)
        assertEquals("2.3.0", parsedCustom.versionName)
        assertTrue(updater.isNewerVersion(parsedCustom.versionCode, parsedCustom.versionName, 6, "2.2.0"))
        assertFalse(updater.isNewerVersion(6, "2.2.0", 6, "2.2.0"))

        val ghJson = """
            {
              "tag_name": "v2.4.1",
              "body": "New features",
              "assets": [
                {"browser_download_url": "https://github.com/u/r/releases/download/v2.4.1/camlan.apk"}
              ]
            }
        """.trimIndent()
        val parsedGh = updater.parseReleaseJson(ghJson)
        assertNotNull(parsedGh)
        assertEquals("2.4.1", parsedGh!!.versionName)
        assertTrue(updater.isNewerVersion(parsedGh.versionCode, parsedGh.versionName, 6, "2.2.0"))
        assertFalse(updater.isNewerVersion(0, "2.2.0", 6, "2.2.0"))
    }

    @Test
    fun appLogger_redactsSecretsAndDiagnosesCommonErrors() {
        val masked = AppLogger.redactSensitive(
            "Lỗi phát url=rtsp://admin:MYSECRET@192.168.1.113:554/h264_stream Authorization: Digest abc123"
        )
        assertFalse(masked.contains("MYSECRET"))
        assertTrue(masked.contains("rtsp://admin:****@192.168.1.113:554/h264_stream"))
        assertFalse(masked.contains("abc123"))

        val fakeLogs = listOf(
            LogEntry(1, "10:00:01", LogLevel.ERROR, "RTSP", "Xác thực thất bại 401 tại 192.168.1.113"),
            LogEntry(2, "10:00:02", LogLevel.ERROR, "RTSP", "Không kết nối được cổng RTSP 554 trên 192.168.1.114")
        )
        val hints = AppLogger.analyzeDiagnostics(fakeLogs, lastCrash = "=== CRASH REPORT ===")
        assertTrue(hints.any { it.severity == LogLevel.CRASH })
        assertTrue(hints.any { it.title.contains("401") })
        assertTrue(hints.any { it.title.contains("554") })
    }

    @Test
    fun remoteRouting_switchesBetweenLanAndDdnsAutomatically() {
        val cam = CameraChannel(
            id = 1,
            name = "Phòng Khách",
            brand = CameraBrand.IMOU,
            ip = "192.168.1.9",
            password = "L2209355",
            remoteRtspPort = 5541
        )
        val settings = AppSettings(
            remoteAccessMode = RemoteAccessMode.AUTO,
            remoteHost = "nhatoi.ddns.net"
        )
        val atHome = RtspUrlBuilder.buildLiveUrl(cam, highQuality = true, settings = settings, isAwayFromHome = false)
        val away = RtspUrlBuilder.buildLiveUrl(cam, highQuality = true, settings = settings, isAwayFromHome = true)

        assertTrue(atHome.contains("192.168.1.9:554"))
        assertTrue(away.contains("nhatoi.ddns.net:5541"))
    }

    @Test
    fun twoWayAudio_encodesG711AndParsesOnvifBackchannelSdp() {
        val aLawSilence = TwoWayAudioManager.pcm16ToALaw(0)
        val uLawSilence = TwoWayAudioManager.pcm16ToULaw(0)
        assertEquals(0xD5.toByte(), aLawSilence)
        assertEquals(0xFF.toByte(), uLawSilence)

        val sdp = """
            v=0
            m=video 0 RTP/AVP 96
            a=control:trackID=0
            m=audio 0 RTP/AVP 8
            a=rtpmap:8 PCMA/8000
            a=sendonly
            a=control:trackID=2
        """.trimIndent()
        val mgr = TwoWayAudioManager()
        val track = mgr.parseBackchannelSdp(sdp, "rtsp://192.168.1.9:554/cam/realmonitor?channel=1&subtype=0")
        assertNotNull(track)
        assertEquals(8, track!!.payloadType)
        assertTrue(track.controlUrl.endsWith("/trackID=2"))
    }

    @Test
    fun embeddedTailscaleTunnel_rewritesCameraUrlToLoopbackWhenAway() {
        try {
            TailscaleTunnelManager.clearTestOverrides()
            TailscaleTunnelManager.testConnectedOverride = true
            TailscaleTunnelManager.testForwarderOverride = { host, port ->
                if (host == "192.168.1.9" && port == 554) 45123 else 45124
            }
            val cam = CameraChannel(
                id = 1,
                name = "Phòng Khách",
                brand = CameraBrand.IMOU,
                ip = "192.168.1.9",
                password = "L2209355"
            )
            val autoSettings = AppSettings(remoteAccessMode = RemoteAccessMode.AUTO)
            val atHomeUrl = RtspUrlBuilder.buildLiveUrl(cam, highQuality = true, settings = autoSettings, isAwayFromHome = false)
            val awayUrl = RtspUrlBuilder.buildLiveUrl(cam, highQuality = true, settings = autoSettings, isAwayFromHome = true)

            assertTrue("At home should stay direct LAN", atHomeUrl.contains("192.168.1.9:554"))
            assertTrue("Away should route via embedded Tailscale loopback", awayUrl.contains("127.0.0.1:45123"))

            val forcedRemoteSettings = AppSettings(remoteAccessMode = RemoteAccessMode.REMOTE_ONLY)
            val forcedUrl = RtspUrlBuilder.buildLiveUrl(cam, highQuality = false, settings = forcedRemoteSettings, isAwayFromHome = false)
            assertTrue("REMOTE_ONLY should tunnel even on LAN", forcedUrl.contains("127.0.0.1:45123"))
        } finally {
            TailscaleTunnelManager.clearTestOverrides()
        }
    }

    @Test
    fun sameSubnetAwayWifi_isDetectedAutomaticallyWhenHomeCamerasUnreachable() {
        // 1. At home on 192.168.1.x with cameras reachable -> NOT away
        val atHome = LanScanner.evaluateAwayStatus(
            subnetMatchesHome = true,
            hasExternalVpn = false,
            isCellularOnly = false,
            hasLanInfo = true,
            hasConfiguredCameras = true,
            homeCameraLanReachable = true
        )
        assertEquals(false to false, atHome)

        // 2. Office/cafe Wi-Fi sharing 192.168.1.x with home cameras unreachable -> AWAY + sameSubnetAway!
        val officeSameSubnet = LanScanner.evaluateAwayStatus(
            subnetMatchesHome = true,
            hasExternalVpn = false,
            isCellularOnly = false,
            hasLanInfo = true,
            hasConfiguredCameras = true,
            homeCameraLanReachable = false
        )
        assertEquals(true to true, officeSameSubnet)

        // 3. Different subnet Wi-Fi (e.g. 192.168.0.x) -> AWAY, not sameSubnetAway
        val diffSubnet = LanScanner.evaluateAwayStatus(
            subnetMatchesHome = false,
            hasExternalVpn = false,
            isCellularOnly = false,
            hasLanInfo = true,
            hasConfiguredCameras = true,
            homeCameraLanReachable = false
        )
        assertEquals(true to false, diffSubnet)

        // 4. Cellular 4G/5G -> AWAY
        val cellular = LanScanner.evaluateAwayStatus(
            subnetMatchesHome = false,
            hasExternalVpn = false,
            isCellularOnly = true,
            hasLanInfo = false,
            hasConfiguredCameras = true,
            homeCameraLanReachable = false
        )
        assertEquals(true to false, cellular)
    }
}
