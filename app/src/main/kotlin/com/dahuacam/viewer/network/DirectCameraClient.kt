package com.dahuacam.viewer.network

import android.util.Base64
import com.dahuacam.viewer.logging.AppLogger
import com.dahuacam.viewer.model.AppSettings
import com.dahuacam.viewer.model.CameraBrand
import com.dahuacam.viewer.model.CameraChannel
import com.dahuacam.viewer.model.RtspTestResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.TimeUnit

class DirectCameraClient {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .writeTimeout(4, TimeUnit.SECONDS)
        .build()

    /**
     * Tests direct RTSP DESCRIBE handshake (with Digest/Basic auth & automatic fresh-socket retry)
     * against the camera IP and automatically verifies BOTH Main & Sub RTSP paths for Imou / Ezviz / ONVIF.
     */
    suspend fun testAndResolveRtsp(
        camera: CameraChannel,
        settings: AppSettings? = null,
        isAwayFromHome: Boolean = false
    ): RtspTestResult = withContext(Dispatchers.IO) {
        val rawIp = camera.ip.trim()
        val rawPort = camera.rtspPort.coerceIn(1, 65535)
        if (rawIp.isBlank()) {
            return@withContext RtspTestResult(false, message = "Vui lòng nhập địa chỉ IP của camera.")
        }
        val (ip, port) = TailscaleTunnelManager.resolveEndpoint(rawIp, rawPort, settings, isAwayFromHome)

        val portReachable = try {
            Socket().use { s ->
                s.connect(InetSocketAddress(ip, port), 2500)
                true
            }
        } catch (_: Exception) {
            false
        }

        if (!portReachable) {
            AppLogger.e("RTSP", "Không kết nối được cổng RTSP $port trên $ip (${camera.brand.label})")
            val hint = when (camera.brand) {
                CameraBrand.EZVIZ ->
                    "Không kết nối được cổng RTSP $port trên $ip.\n• Với camera Ezviz: mở app Ezviz -> Cài đặt camera -> bật 'Xem trực tiếp trong mạng LAN (LAN Live View)' và tắt 'Mã hóa hình ảnh'."
                CameraBrand.IMOU ->
                    "Không kết nối được cổng RTSP $port trên $ip.\n• Kiểm tra điện thoại có đang chung Wi-Fi với camera Imou và đúng IP hay chưa."
                CameraBrand.ONVIF ->
                    "Không kết nối được cổng RTSP $port trên $ip. Hãy kiểm tra IP và đảm bảo camera đang bật."
            }
            return@withContext RtspTestResult(false, message = hint)
        }

        val candidates: List<Pair<String, String>> = when (camera.brand) {
            CameraBrand.IMOU -> listOf(
                "/cam/realmonitor?channel=1&subtype=0" to "/cam/realmonitor?channel=1&subtype=1",
                "/cam/realmonitor?channel=1&subtype=0&unicast=true&proto=Onvif" to "/cam/realmonitor?channel=1&subtype=1&unicast=true&proto=Onvif",
                "/live/ch00_0" to "/live/ch00_1"
            )
            CameraBrand.EZVIZ -> listOf(
                "/h264_stream" to "/h264/ch1/sub/av_stream",
                "/Streaming/Channels/101" to "/Streaming/Channels/102",
                "/h264/ch1/main/av_stream" to "/h264/ch1/sub/av_stream",
                "/ch1/main/av_stream" to "/ch1/sub/av_stream"
            )
            CameraBrand.ONVIF -> listOf(
                camera.mainRtspPath.ifBlank { "/stream1" } to camera.subRtspPath.ifBlank { "/stream2" },
                "/cam/realmonitor?channel=1&subtype=0" to "/cam/realmonitor?channel=1&subtype=1",
                "/h264_stream" to "/h264/ch1/sub/av_stream",
                "/Streaming/Channels/101" to "/Streaming/Channels/102"
            )
        }

        val user = camera.username.trim().ifBlank { "admin" }
        val pass = camera.password.trim()
        var got401 = false
        var lastStatus = ""

        for ((mainPath, subPath) in candidates) {
            val probe = rtspDescribe(ip, port, mainPath, user, pass)
            AppLogger.i("RTSP", "DESCRIBE $ip:$port$mainPath -> mã ${probe.statusCode} (${probe.statusLine})")
            when (probe.statusCode) {
                200 -> {
                    // Verify sub-stream too! If camera doesn't expose sub-stream (common on Ezviz), reuse mainPath
                    val subProbe = if (subPath != mainPath) {
                        rtspDescribe(ip, port, subPath, user, pass)
                    } else {
                        probe
                    }
                    val verifiedSub = if (subProbe.statusCode == 200) subPath else mainPath
                    AppLogger.i("RTSP", "Kết nối OK tới $ip (${camera.brand.label}) | main=$mainPath | sub=$verifiedSub")
                    return@withContext RtspTestResult(
                        success = true,
                        resolvedMainPath = mainPath,
                        resolvedSubPath = verifiedSub,
                        message = "Kết nối thành công tới ${camera.brand.label} ($ip)!\nLuồng chính: $mainPath"
                    )
                }
                401 -> {
                    got401 = true
                    lastStatus = "401 Unauthorized"
                }
                else -> {
                    lastStatus = "RTSP ${probe.statusCode} ${probe.statusLine}"
                }
            }
        }

        if (got401) {
            AppLogger.e("RTSP", "Xác thực thất bại 401 tại $ip (${camera.brand.label}) — kiểm tra Safety/Verification Code")
            val passHint = when (camera.brand) {
                CameraBrand.IMOU -> "Sai mật khẩu (401)! Hãy kiểm tra lại mã Safety Code in dưới đế camera Imou (viết HOA chính xác, không khoảng trắng)."
                CameraBrand.EZVIZ -> "Sai mật khẩu (401)! Hãy kiểm tra lại mã Verification Code 6 ký tự trên tem camera Ezviz (viết HOA chính xác)."
                CameraBrand.ONVIF -> "Sai tài khoản hoặc mật khẩu RTSP (401)."
            }
            return@withContext RtspTestResult(false, message = passHint)
        }

        RtspTestResult(
            false,
            message = "Đã kết nối tới $ip:$port nhưng không mở được luồng video ($lastStatus). Hãy kiểm tra lại hãng camera hoặc bật LAN Live View."
        )
    }

    suspend fun sendDirectPtz(
        camera: CameraChannel,
        direction: String,
        start: Boolean,
        settings: AppSettings? = null,
        isAwayFromHome: Boolean = false
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val ip = camera.ip.trim()
        if (ip.isBlank()) return@withContext Result.failure(Exception("Chưa có IP camera."))

        if (camera.brand == CameraBrand.IMOU) {
            val cgiResult = sendDahuaCameraPtzCgi(camera, direction, start, settings, isAwayFromHome)
            if (cgiResult.isSuccess) return@withContext cgiResult
        }

        val onvifResult = sendOnvifSoapPtz(camera, direction, start, settings, isAwayFromHome)
        if (onvifResult.isSuccess) return@withContext onvifResult

        val friendlyMsg = if (camera.brand == CameraBrand.EZVIZ) {
            "Dòng Ezviz này khóa quay quét PTZ trong mạng LAN (chỉ cho xem video RTSP)."
        } else {
            "Camera ${camera.name} không hỗ trợ xoay PTZ qua mạng LAN."
        }
        Result.failure(Exception(friendlyMsg))
    }

    private fun sendDahuaCameraPtzCgi(
        camera: CameraChannel,
        code: String,
        start: Boolean,
        settings: AppSettings? = null,
        isAwayFromHome: Boolean = false
    ): Result<Unit> {
        val action = if (start) "start" else "stop"
        val (host, port) = TailscaleTunnelManager.resolveEndpoint(
            camera.ip.trim(),
            camera.httpPort.coerceIn(1, 65535),
            settings,
            isAwayFromHome
        )
        val path = "/cgi-bin/ptz.cgi?action=$action&channel=1&code=$code&arg1=0&arg2=3&arg3=0"
        val url = "http://$host:$port$path"
        return try {
            val firstReq = Request.Builder().url(url).get().build()
            httpClient.newCall(firstReq).execute().use { firstResp ->
                if (firstResp.code == 200) return Result.success(Unit)
                if (firstResp.code != 401) return Result.failure(Exception("HTTP ${firstResp.code}"))

                val wwwAuth = firstResp.header("WWW-Authenticate")
                    ?: return Result.failure(Exception("401"))
                val digest = buildDigestAuthHeader(
                    authHeader = wwwAuth,
                    username = camera.username.ifBlank { "admin" },
                    password = camera.password.trim(),
                    method = "GET",
                    uri = path
                ) ?: return Result.failure(Exception("401"))

                val authedReq = Request.Builder().url(url).header("Authorization", digest).get().build()
                httpClient.newCall(authedReq).execute().use { secondResp ->
                    if (secondResp.code == 200) Result.success(Unit)
                    else Result.failure(Exception("HTTP ${secondResp.code}"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun sendOnvifSoapPtz(
        camera: CameraChannel,
        code: String,
        start: Boolean,
        settings: AppSettings? = null,
        isAwayFromHome: Boolean = false
    ): Result<Unit> {
        val (pan, tilt, zoom) = when (code) {
            "Left" -> Triple(-0.5f, 0f, 0f)
            "Right" -> Triple(0.5f, 0f, 0f)
            "Up" -> Triple(0f, 0.5f, 0f)
            "Down" -> Triple(0f, -0.5f, 0f)
            "ZoomTele" -> Triple(0f, 0f, 0.5f)
            "ZoomWide" -> Triple(0f, 0f, -0.5f)
            else -> Triple(0f, 0f, 0f)
        }
        val bodyXml = if (start) {
            """
            <tptz:ContinuousMove xmlns:tptz="http://www.onvif.org/ver20/ptz/wsdl" xmlns:tt="http://www.onvif.org/ver10/schema">
                <tptz:ProfileToken>Profile_1</tptz:ProfileToken>
                <tptz:Velocity>
                    <tt:PanTilt x="$pan" y="$tilt"/>
                    <tt:Zoom x="$zoom"/>
                </tptz:Velocity>
            </tptz:ContinuousMove>
            """.trimIndent()
        } else {
            """
            <tptz:Stop xmlns:tptz="http://www.onvif.org/ver20/ptz/wsdl">
                <tptz:ProfileToken>Profile_1</tptz:ProfileToken>
                <tptz:PanTilt>true</tptz:PanTilt>
                <tptz:Zoom>true</tptz:Zoom>
            </tptz:Stop>
            """.trimIndent()
        }

        val securityHeader = buildWsseHeader(camera.username.ifBlank { "admin" }, camera.password.trim())
        val envelope = """
            <?xml version="1.0" encoding="UTF-8"?>
            <s:Envelope xmlns:s="http://www.w3.org/2003/05/soap-envelope">
                <s:Header>$securityHeader</s:Header>
                <s:Body>$bodyXml</s:Body>
            </s:Envelope>
        """.trimIndent()

        val candidatePorts = listOf(camera.httpPort.coerceIn(1, 65535), 80, 8899, 8000).distinct()
        val mediaType = "application/soap+xml; charset=utf-8".toMediaType()
        for (rawPort in candidatePorts) {
            val (host, port) = TailscaleTunnelManager.resolveEndpoint(camera.ip.trim(), rawPort, settings, isAwayFromHome)
            val url = "http://$host:$port/onvif/ptz_service"
            try {
                val req = Request.Builder()
                    .url(url)
                    .post(envelope.toRequestBody(mediaType))
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (resp.code in 200..299) {
                        return Result.success(Unit)
                    }
                }
            } catch (_: Exception) {
                // try next candidate port
            }
        }
        return Result.failure(Exception("ONVIF PTZ unavailable"))
    }

    private fun buildWsseHeader(username: String, password: String): String {
        val nonceBytes = UUID.randomUUID().toString().toByteArray(Charsets.UTF_8).copyOf(16)
        val df = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val created = df.format(Date())
        val sha1 = MessageDigest.getInstance("SHA-1").apply {
            update(nonceBytes)
            update(created.toByteArray(Charsets.UTF_8))
            update(password.toByteArray(Charsets.UTF_8))
        }.digest()
        val digestB64 = Base64.encodeToString(sha1, Base64.NO_WRAP)
        val nonceB64 = Base64.encodeToString(nonceBytes, Base64.NO_WRAP)
        return """
            <wsse:Security xmlns:wsse="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-secext-1.0.xsd"
                xmlns:wsu="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-utility-1.0.xsd">
                <wsse:UsernameToken>
                    <wsse:Username>$username</wsse:Username>
                    <wsse:Password Type="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-username-token-profile-1.0#PasswordDigest">$digestB64</wsse:Password>
                    <wsse:Nonce EncodingType="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-soap-message-security-1.0#Base64Binary">$nonceB64</wsse:Nonce>
                    <wsu:Created>$created</wsu:Created>
                </wsse:UsernameToken>
            </wsse:Security>
        """.trimIndent()
    }

    private data class RtspRawResponse(
        val statusCode: Int,
        val statusLine: String,
        val wwwAuthenticate: String?
    )

    private fun rtspDescribe(
        ip: String,
        port: Int,
        path: String,
        username: String,
        password: String
    ): RtspRawResponse {
        val cleanPath = if (path.startsWith("/")) path else "/$path"
        val rtspUri = "rtsp://$ip:$port$cleanPath"

        return try {
            var first: RtspRawResponse
            var authHeader: String? = null
            var second: RtspRawResponse? = null

            Socket().use { socket ->
                socket.connect(InetSocketAddress(ip, port), 2500)
                socket.soTimeout = 3000

                first = sendRtspDescribeOnce(socket, rtspUri, cseq = 1, authHeader = null)
                val challenge = first.wwwAuthenticate
                if (first.statusCode != 401 || challenge == null) {
                    return first
                }

                authHeader = when {
                    challenge.startsWith("Digest ", ignoreCase = true) ->
                        buildDigestAuthHeader(challenge, username, password, "DESCRIBE", rtspUri)
                    challenge.startsWith("Basic ", ignoreCase = true) ->
                        "Basic " + Base64.encodeToString("$username:$password".toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
                    else -> null
                } ?: return first

                second = runCatching {
                    sendRtspDescribeOnce(socket, rtspUri, cseq = 2, authHeader = authHeader)
                }.getOrNull()
            }

            // Many Ezviz/Imou cameras close TCP socket right after 401; retry on a fresh socket!
            val secondResp = second
            if (secondResp != null && secondResp.statusCode > 0) {
                return secondResp
            }

            Socket().use { freshSocket ->
                freshSocket.connect(InetSocketAddress(ip, port), 2500)
                freshSocket.soTimeout = 3000
                sendRtspDescribeOnce(freshSocket, rtspUri, cseq = 2, authHeader = authHeader)
            }
        } catch (e: Exception) {
            RtspRawResponse(0, e.localizedMessage ?: "Timeout", null)
        }
    }

    private fun sendRtspDescribeOnce(
        socket: Socket,
        rtspUri: String,
        cseq: Int,
        authHeader: String?
    ): RtspRawResponse {
        val sb = StringBuilder()
        sb.append("DESCRIBE $rtspUri RTSP/1.0\r\n")
        sb.append("CSeq: $cseq\r\n")
        sb.append("Accept: application/sdp\r\n")
        sb.append("User-Agent: CamLANViewer/2.1\r\n")
        if (authHeader != null) {
            sb.append("Authorization: $authHeader\r\n")
        }
        sb.append("\r\n")

        socket.getOutputStream().write(sb.toString().toByteArray(Charsets.US_ASCII))
        socket.getOutputStream().flush()

        val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
        val statusLine = reader.readLine() ?: return RtspRawResponse(0, "No response", null)
        val statusCode = Regex("""RTSP/\d\.\d\s+(\d{3})""").find(statusLine)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0

        var wwwAuth: String? = null
        var contentLength = 0
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isBlank()) break
            if (line.startsWith("WWW-Authenticate:", ignoreCase = true)) {
                val value = line.substringAfter(":").trim()
                if (wwwAuth == null || value.startsWith("Digest ", ignoreCase = true)) {
                    wwwAuth = value
                }
            } else if (line.startsWith("Content-Length:", ignoreCase = true)) {
                contentLength = line.substringAfter(":").trim().toIntOrNull() ?: 0
            }
        }
        if (contentLength > 0 && contentLength < 32768) {
            val discard = CharArray(contentLength)
            var read = 0
            while (read < contentLength) {
                val n = reader.read(discard, read, contentLength - read)
                if (n <= 0) break
                read += n
            }
        }
        return RtspRawResponse(statusCode, statusLine, wwwAuth)
    }

    internal fun buildDigestAuthHeader(
        authHeader: String,
        username: String,
        password: String,
        method: String,
        uri: String
    ): String? {
        if (!authHeader.startsWith("Digest ", ignoreCase = true)) return null
        val params = mutableMapOf<String, String>()
        val pattern = Regex("""(\w+)=(?:"([^"]*)"|([^,\s]*))""")
        pattern.findAll(authHeader.substringAfter(" ")).forEach { match ->
            val key = match.groupValues[1].lowercase(Locale.US)
            val value = match.groupValues[2].ifEmpty { match.groupValues[3] }
            params[key] = value
        }
        val realm = params["realm"] ?: return null
        val nonce = params["nonce"] ?: return null
        val qopOptions = params["qop"]?.split(",")?.map { it.trim() } ?: emptyList()
        val qop = when {
            qopOptions.contains("auth") -> "auth"
            qopOptions.isNotEmpty() -> qopOptions.first()
            else -> null
        }

        val ha1 = md5("$username:$realm:$password")
        val ha2 = md5("$method:$uri")
        val nc = "00000001"
        val cnonce = UUID.randomUUID().toString().replace("-", "").take(16)
        val response = if (!qop.isNullOrEmpty()) {
            md5("$ha1:$nonce:$nc:$cnonce:$qop:$ha2")
        } else {
            md5("$ha1:$nonce:$ha2")
        }

        return buildString {
            append("""Digest username="$username", realm="$realm", nonce="$nonce", uri="$uri", response="$response"""")
            if (!qop.isNullOrEmpty()) {
                append(""", qop=$qop, nc=$nc, cnonce="$cnonce"""")
            }
        }
    }

    private fun md5(input: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
