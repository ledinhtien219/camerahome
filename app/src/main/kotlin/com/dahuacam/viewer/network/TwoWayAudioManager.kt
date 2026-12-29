package com.dahuacam.viewer.network

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.util.Base64
import com.dahuacam.viewer.logging.AppLogger
import com.dahuacam.viewer.model.AppSettings
import com.dahuacam.viewer.model.CameraBrand
import com.dahuacam.viewer.model.CameraChannel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.DataOutputStream
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.sqrt

sealed interface TalkbackState {
    data object Idle : TalkbackState
    data object Connecting : TalkbackState
    data class Active(val protocolLabel: String) : TalkbackState
    data class Error(val message: String) : TalkbackState
}

/**
 * Real-time Two-Way Audio (Intercom / Đàm thoại) over Wi-Fi/LAN:
 * 1) ONVIF Profile T RTSP Backchannel (Require: www.onvif.org/ver20/backchannel) -> G.711A / G.711U RTP over TCP
 * 2) Dahua / Imou HTTP Audio Talkback fallback (/cgi-bin/audio.cgi?action=postAudio)
 */
class TwoWayAudioManager {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeJob: Job? = null

    private val _state = MutableStateFlow<TalkbackState>(TalkbackState.Idle)
    val state: StateFlow<TalkbackState> = _state.asStateFlow()

    private val _micLevel = MutableStateFlow(0f)
    val micLevel: StateFlow<Float> = _micLevel.asStateFlow()

    fun startTalk(
        camera: CameraChannel,
        demoMode: Boolean,
        settings: AppSettings? = null,
        isAwayFromHome: Boolean = false
    ) {
        stopTalk()
        if (demoMode) {
            _state.value = TalkbackState.Active("Demo Mic")
            activeJob = scope.launch {
                runDemoMicMeter()
            }
            return
        }
        val ip = camera.ip.trim()
        if (ip.isBlank()) {
            _state.value = TalkbackState.Error("Chưa có IP camera để đàm thoại.")
            return
        }

        _state.value = TalkbackState.Connecting
        AppLogger.i("AUDIO", "Bắt đầu kết nối đàm thoại 2 chiều tới ${camera.name} ($ip)")

        activeJob = scope.launch {
            try {
                // Attempt 1: Standard ONVIF RTSP Backchannel (works on Imou & ONVIF-enabled Ezviz/IP cams)
                val rtspSession = negotiateRtspBackchannel(camera, settings, isAwayFromHome)
                if (rtspSession != null) {
                    AppLogger.i("AUDIO", "Đàm thoại ONVIF RTSP Backchannel kết nối OK tới $ip (payload=${rtspSession.payloadType})")
                    _state.value = TalkbackState.Active("ONVIF Backchannel (${if (rtspSession.payloadType == 0) "PCMU" else "PCMA"})")
                    streamMicOverRtspBackchannel(rtspSession)
                    return@launch
                }

                // Attempt 2: Dahua / Imou HTTP Talkback CGI
                if (camera.brand == CameraBrand.IMOU) {
                    val cgiSocket = openDahuaHttpAudioStream(camera, settings, isAwayFromHome)
                    if (cgiSocket != null) {
                        AppLogger.i("AUDIO", "Đàm thoại Imou HTTP Talkback kết nối OK tới $ip")
                        _state.value = TalkbackState.Active("Imou Audio CGI")
                        streamMicOverRawG711(cgiSocket)
                        return@launch
                    }
                }

                val hint = if (camera.brand == CameraBrand.EZVIZ) {
                    "Dòng Ezviz này không mở kênh đàm thoại nội bộ (ONVIF Backchannel) qua LAN — chỉ hỗ trợ đàm thoại trên app Ezviz Cloud."
                } else {
                    "Camera ${camera.name} chưa bật hoặc không hỗ trợ đàm thoại 2 chiều qua mạng LAN."
                }
                AppLogger.w("AUDIO", "Đàm thoại không khả dụng tại $ip: $hint")
                _state.value = TalkbackState.Error(hint)
            } catch (_: CancellationException) {
                // normal stop
            } catch (e: Exception) {
                val msg = "Lỗi đàm thoại: ${e.localizedMessage ?: "Mất kết nối"}"
                AppLogger.e("AUDIO", "$ip -> $msg")
                _state.value = TalkbackState.Error(msg)
            } finally {
                _micLevel.value = 0f
                if (_state.value is TalkbackState.Active || _state.value is TalkbackState.Connecting) {
                    _state.value = TalkbackState.Idle
                }
            }
        }
    }

    fun stopTalk() {
        activeJob?.cancel()
        activeJob = null
        _micLevel.value = 0f
        if (_state.value !is TalkbackState.Idle) {
            _state.value = TalkbackState.Idle
        }
    }

    fun clearError() {
        if (_state.value is TalkbackState.Error) {
            _state.value = TalkbackState.Idle
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun runDemoMicMeter() {
        val sampleRate = 8000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(1600)
        val recorder = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf
            )
        }.getOrNull()

        if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder?.release()
            return
        }
        val frame = ShortArray(160)
        try {
            recorder.startRecording()
            while (scope.isActive && activeJob?.isActive == true) {
                val read = recorder.read(frame, 0, frame.size)
                if (read > 0) {
                    _micLevel.value = computeNormalizedRms(frame, read)
                }
            }
        } finally {
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
        }
    }

    private data class BackchannelSession(
        val socket: Socket,
        val interleavedChannel: Int,
        val payloadType: Int, // 8 = PCMA (G.711 A-law), 0 = PCMU (G.711 u-law)
        val sessionId: String,
        val baseUri: String
    )

    internal data class BackchannelTrackInfo(
        val controlUrl: String,
        val payloadType: Int
    )

    internal fun parseBackchannelSdp(sdp: String, baseUri: String): BackchannelTrackInfo? {
        val sections = sdp.split(Regex("(?=m=)")).drop(1)
        for (section in sections) {
            val lines = section.lines().map { it.trim() }
            val mediaLine = lines.firstOrNull { it.startsWith("m=") } ?: continue
            if (!mediaLine.startsWith("m=audio", ignoreCase = true)) continue
            val isSendOnly = lines.any { it.equals("a=sendonly", ignoreCase = true) }
            if (!isSendOnly) continue

            val controlAttr = lines.firstOrNull { it.startsWith("a=control:", ignoreCase = true) }
                ?.substringAfter(":")?.trim().orEmpty()
            val controlUrl = when {
                controlAttr.startsWith("rtsp://", ignoreCase = true) -> controlAttr
                controlAttr.isNotBlank() -> "${baseUri.trimEnd('/')}/${controlAttr.trimStart('/')}"
                else -> baseUri
            }
            val payloadType = when {
                lines.any { it.contains("PCMA/8000", ignoreCase = true) } -> 8
                lines.any { it.contains("PCMU/8000", ignoreCase = true) } -> 0
                mediaLine.contains(" 8") -> 8
                else -> 0
            }
            return BackchannelTrackInfo(controlUrl = controlUrl, payloadType = payloadType)
        }
        return null
    }

    private fun negotiateRtspBackchannel(
        camera: CameraChannel,
        settings: AppSettings?,
        isAwayFromHome: Boolean
    ): BackchannelSession? {
        val rawIp = camera.ip.trim()
        val rawPort = camera.rtspPort.coerceIn(1, 65535)
        val (ip, port) = TailscaleTunnelManager.resolveEndpoint(rawIp, rawPort, settings, isAwayFromHome)
        val path = camera.mainRtspPath.trim().ifEmpty { camera.brand.defaultMainPath }
        val cleanPath = if (path.startsWith("/")) path else "/$path"
        val baseUri = "rtsp://$ip:$port$cleanPath"
        val user = camera.username.trim().ifBlank { "admin" }
        val pass = camera.password.trim()

        val socket = Socket()
        try {
            socket.connect(InetSocketAddress(ip, port), 3000)
            socket.soTimeout = 3500
            val out = socket.getOutputStream()
            val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
            var cseq = 1
            var authHeader: String? = null

            fun sendReq(method: String, uri: String, extraHeaders: List<String> = emptyList()): Triple<Int, Map<String, String>, String> {
                val sb = StringBuilder()
                sb.append("$method $uri RTSP/1.0\r\n")
                sb.append("CSeq: ${cseq++}\r\n")
                sb.append("User-Agent: CamLANViewer/2.6\r\n")
                extraHeaders.forEach { sb.append("$it\r\n") }
                authHeader?.let { sb.append("Authorization: $it\r\n") }
                sb.append("\r\n")
                out.write(sb.toString().toByteArray(Charsets.US_ASCII))
                out.flush()

                val statusLine = reader.readLine() ?: return Triple(0, emptyMap(), "")
                val code = Regex("""RTSP/\d\.\d\s+(\d{3})""").find(statusLine)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                val headers = mutableMapOf<String, String>()
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isBlank()) break
                    val idx = line.indexOf(':')
                    if (idx > 0) {
                        val k = line.substring(0, idx).trim().lowercase(Locale.US)
                        val v = line.substring(idx + 1).trim()
                        if (k != "www-authenticate" || !headers.containsKey(k) || v.startsWith("Digest ", true)) {
                            headers[k] = v
                        }
                    }
                }
                val contentLen = headers["content-length"]?.toIntOrNull() ?: 0
                val body = if (contentLen in 1..65536) {
                    val buf = CharArray(contentLen)
                    var read = 0
                    while (read < contentLen) {
                        val n = reader.read(buf, read, contentLen - read)
                        if (n <= 0) break
                        read += n
                    }
                    String(buf, 0, read)
                } else ""
                return Triple(code, headers, body)
            }

            // 1. DESCRIBE with ONVIF backchannel header
            val bcHeaders = listOf("Accept: application/sdp", "Require: www.onvif.org/ver20/backchannel")
            var (code, respHeaders, respBody) = sendReq("DESCRIBE", baseUri, bcHeaders)
            if (code == 401) {
                val wwwAuth = respHeaders["www-authenticate"] ?: return null.also { runCatching { socket.close() } }
                authHeader = buildAuth(wwwAuth, user, pass, "DESCRIBE", baseUri)
                val second = sendReq("DESCRIBE", baseUri, bcHeaders)
                code = second.first
                respHeaders = second.second
                respBody = second.third
            }
            if (code != 200) {
                AppLogger.i("AUDIO", "RTSP Backchannel DESCRIBE tại $ip trả mã $code")
                runCatching { socket.close() }
                return null
            }

            val track = parseBackchannelSdp(respBody, baseUri)
            if (track == null) {
                AppLogger.i("AUDIO", "SDP tại $ip không có track a=sendonly (backchannel)")
                runCatching { socket.close() }
                return null
            }

            // 2. SETUP audio backchannel over TCP interleaved 0-1
            respHeaders["www-authenticate"]?.let {
                authHeader = buildAuth(it, user, pass, "SETUP", track.controlUrl)
            }
            val setupHeaders = listOf(
                "Transport: RTP/AVP/TCP;unicast;interleaved=0-1",
                "Require: www.onvif.org/ver20/backchannel"
            )
            var (setupCode, setupHeadersMap, _) = sendReq("SETUP", track.controlUrl, setupHeaders)
            if (setupCode == 401) {
                val wwwAuth = setupHeadersMap["www-authenticate"]
                if (wwwAuth != null) {
                    authHeader = buildAuth(wwwAuth, user, pass, "SETUP", track.controlUrl)
                    val s2 = sendReq("SETUP", track.controlUrl, setupHeaders)
                    setupCode = s2.first
                    setupHeadersMap = s2.second
                }
            }
            if (setupCode != 200) {
                AppLogger.i("AUDIO", "RTSP Backchannel SETUP tại $ip trả mã $setupCode")
                runCatching { socket.close() }
                return null
            }

            val sessionId = setupHeadersMap["session"]?.substringBefore(";")?.trim().orEmpty()
            val transport = setupHeadersMap["transport"].orEmpty()
            val interleavedCh = Regex("""interleaved=(\d+)""").find(transport)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0

            // 3. PLAY to activate backchannel
            val playHeaders = buildList {
                if (sessionId.isNotBlank()) add("Session: $sessionId")
                add("Require: www.onvif.org/ver20/backchannel")
            }
            var (playCode, playHeadersMap, _) = sendReq("PLAY", baseUri, playHeaders)
            if (playCode == 401) {
                val wwwAuth = playHeadersMap["www-authenticate"]
                if (wwwAuth != null) {
                    authHeader = buildAuth(wwwAuth, user, pass, "PLAY", baseUri)
                    playCode = sendReq("PLAY", baseUri, playHeaders).first
                }
            }
            if (playCode != 200) {
                AppLogger.i("AUDIO", "RTSP Backchannel PLAY tại $ip trả mã $playCode")
                runCatching { socket.close() }
                return null
            }

            return BackchannelSession(
                socket = socket,
                interleavedChannel = interleavedCh,
                payloadType = track.payloadType,
                sessionId = sessionId,
                baseUri = baseUri
            )
        } catch (e: Exception) {
            AppLogger.i("AUDIO", "ONVIF Backchannel tại $ip không khả dụng: ${e.localizedMessage}")
            runCatching { socket.close() }
            return null
        }
    }

    private fun openDahuaHttpAudioStream(
        camera: CameraChannel,
        settings: AppSettings?,
        isAwayFromHome: Boolean
    ): Socket? {
        val rawIp = camera.ip.trim()
        val rawPort = camera.httpPort.coerceIn(1, 65535)
        val (ip, port) = TailscaleTunnelManager.resolveEndpoint(rawIp, rawPort, settings, isAwayFromHome)
        val path = "/cgi-bin/audio.cgi?action=postAudio&httptype=singlepart&channel=1"
        val user = camera.username.trim().ifBlank { "admin" }
        val pass = camera.password.trim()

        return try {
            // Probe auth challenge first
            var wwwAuth: String? = null
            Socket().use { probe ->
                probe.connect(InetSocketAddress(ip, port), 2500)
                probe.soTimeout = 2500
                val req = "POST $path HTTP/1.1\r\nHost: $ip:$port\r\nContent-Type: Audio/G.711A\r\nContent-Length: 0\r\n\r\n"
                probe.getOutputStream().write(req.toByteArray(Charsets.US_ASCII))
                probe.getOutputStream().flush()
                val reader = BufferedReader(InputStreamReader(probe.getInputStream()))
                val statusLine = reader.readLine() ?: return null
                if (!statusLine.contains("401") && !statusLine.contains("200")) return null
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isBlank()) break
                    if (line.startsWith("WWW-Authenticate:", ignoreCase = true)) {
                        wwwAuth = line.substringAfter(":").trim()
                    }
                }
            }

            val auth = wwwAuth?.let { buildAuth(it, user, pass, "POST", path) }
            val streamSocket = Socket()
            streamSocket.connect(InetSocketAddress(ip, port), 2500)
            val header = buildString {
                append("POST $path HTTP/1.1\r\n")
                append("Host: $ip:$port\r\n")
                if (auth != null) append("Authorization: $auth\r\n")
                append("Content-Type: Audio/G.711A\r\n")
                append("Content-Length: 9999999\r\n\r\n")
            }
            streamSocket.getOutputStream().write(header.toByteArray(Charsets.US_ASCII))
            streamSocket.getOutputStream().flush()
            streamSocket
        } catch (_: Exception) {
            null
        }
    }

    @SuppressLint("MissingPermission")
    private fun streamMicOverRtspBackchannel(session: BackchannelSession) {
        val sampleRate = 8000
        val frameSamples = 160 // 20ms at 8kHz
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(frameSamples * 8)

        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf
        )
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            runCatching { session.socket.close() }
            throw IllegalStateException("Không thể khởi tạo micro Android.")
        }

        val aec = if (AcousticEchoCanceler.isAvailable()) runCatching { AcousticEchoCanceler.create(recorder.audioSessionId) }.getOrNull() else null
        val ns = if (NoiseSuppressor.isAvailable()) runCatching { NoiseSuppressor.create(recorder.audioSessionId) }.getOrNull() else null

        val pcmBuf = ShortArray(frameSamples)
        val g711Buf = ByteArray(frameSamples)
        val rtpHeader = ByteArray(12)
        val ssrc = (System.nanoTime() and 0x7FFFFFFFL).toInt()
        var seq = 1
        var timestamp = 0L

        try {
            recorder.startRecording()
            val out = DataOutputStream(session.socket.getOutputStream())
            while (activeJob?.isActive == true && !session.socket.isClosed) {
                val read = recorder.read(pcmBuf, 0, frameSamples)
                if (read <= 0) continue
                _micLevel.value = computeNormalizedRms(pcmBuf, read)

                for (i in 0 until read) {
                    g711Buf[i] = if (session.payloadType == 0) {
                        pcm16ToULaw(pcmBuf[i])
                    } else {
                        pcm16ToALaw(pcmBuf[i])
                    }
                }

                // Build 12-byte RTP header
                rtpHeader[0] = 0x80.toByte() // V=2
                rtpHeader[1] = (session.payloadType and 0x7F).toByte()
                rtpHeader[2] = ((seq shr 8) and 0xFF).toByte()
                rtpHeader[3] = (seq and 0xFF).toByte()
                rtpHeader[4] = ((timestamp shr 24) and 0xFF).toByte()
                rtpHeader[5] = ((timestamp shr 16) and 0xFF).toByte()
                rtpHeader[6] = ((timestamp shr 8) and 0xFF).toByte()
                rtpHeader[7] = (timestamp and 0xFF).toByte()
                rtpHeader[8] = ((ssrc shr 24) and 0xFF).toByte()
                rtpHeader[9] = ((ssrc shr 16) and 0xFF).toByte()
                rtpHeader[10] = ((ssrc shr 8) and 0xFF).toByte()
                rtpHeader[11] = (ssrc and 0xFF).toByte()

                val rtpLen = 12 + read
                out.writeByte('$'.code)
                out.writeByte(session.interleavedChannel)
                out.writeShort(rtpLen)
                out.write(rtpHeader)
                out.write(g711Buf, 0, read)
                out.flush()

                seq = (seq + 1) and 0xFFFF
                timestamp += read
            }
        } finally {
            runCatching { recorder.stop() }
            runCatching { aec?.release() }
            runCatching { ns?.release() }
            runCatching { recorder.release() }
            runCatching {
                val teardown = "TEARDOWN ${session.baseUri} RTSP/1.0\r\nCSeq: 99\r\nSession: ${session.sessionId}\r\n\r\n"
                session.socket.getOutputStream().write(teardown.toByteArray(Charsets.US_ASCII))
            }
            runCatching { session.socket.close() }
        }
    }

    @SuppressLint("MissingPermission")
    private fun streamMicOverRawG711(socket: Socket) {
        val sampleRate = 8000
        val frameSamples = 160
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(frameSamples * 8)

        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf
        )
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            runCatching { socket.close() }
            throw IllegalStateException("Không thể khởi tạo micro Android.")
        }

        val pcmBuf = ShortArray(frameSamples)
        val g711Buf = ByteArray(frameSamples)
        try {
            recorder.startRecording()
            val out = socket.getOutputStream()
            while (activeJob?.isActive == true && !socket.isClosed) {
                val read = recorder.read(pcmBuf, 0, frameSamples)
                if (read <= 0) continue
                _micLevel.value = computeNormalizedRms(pcmBuf, read)
                for (i in 0 until read) {
                    g711Buf[i] = pcm16ToALaw(pcmBuf[i])
                }
                out.write(g711Buf, 0, read)
                out.flush()
            }
        } finally {
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
            runCatching { socket.close() }
        }
    }

    private fun computeNormalizedRms(samples: ShortArray, count: Int): Float {
        var sum = 0.0
        for (i in 0 until count) {
            val s = samples[i].toDouble()
            sum += s * s
        }
        val rms = sqrt(sum / count.coerceAtLeast(1))
        return (rms / 8000.0).toFloat().coerceIn(0f, 1f)
    }

    private fun buildAuth(wwwAuth: String, user: String, pass: String, method: String, uri: String): String? {
        return when {
            wwwAuth.startsWith("Digest ", ignoreCase = true) -> {
                val params = mutableMapOf<String, String>()
                Regex("""(\w+)=(?:"([^"]*)"|([^,\s]*))""").findAll(wwwAuth.substringAfter(" ")).forEach { m ->
                    params[m.groupValues[1].lowercase(Locale.US)] = m.groupValues[2].ifEmpty { m.groupValues[3] }
                }
                val realm = params["realm"] ?: return null
                val nonce = params["nonce"] ?: return null
                val qop = params["qop"]?.split(",")?.map { it.trim() }?.firstOrNull { it == "auth" }
                val ha1 = md5("$user:$realm:$pass")
                val ha2 = md5("$method:$uri")
                val nc = "00000001"
                val cnonce = UUID.randomUUID().toString().replace("-", "").take(16)
                val response = if (qop != null) md5("$ha1:$nonce:$nc:$cnonce:$qop:$ha2") else md5("$ha1:$nonce:$ha2")
                buildString {
                    append("""Digest username="$user", realm="$realm", nonce="$nonce", uri="$uri", response="$response"""")
                    if (qop != null) append(""", qop=$qop, nc=$nc, cnonce="$cnonce"""")
                }
            }
            wwwAuth.startsWith("Basic ", ignoreCase = true) ->
                "Basic " + Base64.encodeToString("$user:$pass".toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            else -> null
        }
    }

    private fun md5(s: String): String =
        MessageDigest.getInstance("MD5").digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    companion object {
        internal fun pcm16ToALaw(sample: Short): Byte {
            var pcm = sample.toInt()
            val sign = if (pcm >= 0) 0x80 else {
                pcm = -pcm - 1
                0x00
            }
            if (pcm > 32767) pcm = 32767
            val comp: Int = if (pcm >= 256) {
                var exponent = 7
                var expMask = 0x4000
                while ((pcm and expMask) == 0 && exponent > 1) {
                    exponent--
                    expMask = expMask shr 1
                }
                val mantissa = (pcm shr (exponent + 3)) and 0x0F
                (exponent shl 4) or mantissa
            } else {
                pcm shr 4
            }
            return ((sign or comp) xor 0x55).toByte()
        }

        internal fun pcm16ToULaw(sample: Short): Byte {
            var pcm = sample.toInt()
            val sign = if (pcm < 0) {
                pcm = -pcm
                0x80
            } else 0
            if (pcm > 32635) pcm = 32635
            pcm += 0x84
            var exponent = 7
            var expMask = 0x4000
            while ((pcm and expMask) == 0 && exponent > 0) {
                exponent--
                expMask = expMask shr 1
            }
            val mantissa = (pcm shr (exponent + 3)) and 0x0F
            return ((sign or (exponent shl 4) or mantissa) xor 0xFF).toByte()
        }
    }
}
