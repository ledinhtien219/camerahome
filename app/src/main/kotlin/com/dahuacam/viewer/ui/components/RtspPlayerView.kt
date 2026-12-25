package com.dahuacam.viewer.ui.components

import android.app.Activity
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.TextureView
import android.view.ViewGroup
import android.view.WindowManager
import androidx.annotation.OptIn
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.dahuacam.viewer.logging.AppLogger
import com.dahuacam.viewer.model.CameraBrand
import com.dahuacam.viewer.ui.theme.AlertRed
import com.dahuacam.viewer.ui.theme.EzvizSky
import com.dahuacam.viewer.ui.theme.ImouAmber
import com.dahuacam.viewer.ui.theme.LiveGreen
import com.dahuacam.viewer.ui.theme.PrimaryCyan
import com.dahuacam.viewer.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class FrameCaptureController {
    internal var playerViewRef: PlayerView? = null
    internal var textureViewRef: TextureView? = null

    fun captureFrame(onResult: (Bitmap?) -> Unit) {
        // Fast path for VLC Engine TextureView
        val tv = textureViewRef
        if (tv != null && tv.isAvailable && tv.width > 0 && tv.height > 0) {
            val bmp = runCatching { tv.bitmap }.getOrNull()
            if (bmp != null) {
                onResult(bmp)
                return
            }
        }
        // PixelCopy path for ExoPlayer SurfaceView
        val surfaceView = playerViewRef?.videoSurfaceView as? SurfaceView
        if (surfaceView == null || surfaceView.width <= 0 || surfaceView.height <= 0 || !surfaceView.holder.surface.isValid) {
            onResult(null)
            return
        }
        val bitmap = Bitmap.createBitmap(surfaceView.width, surfaceView.height, Bitmap.Config.ARGB_8888)
        try {
            PixelCopy.request(
                surfaceView,
                bitmap,
                { copyResult ->
                    if (copyResult == PixelCopy.SUCCESS) {
                        onResult(bitmap)
                    } else {
                        bitmap.recycle()
                        onResult(null)
                    }
                },
                Handler(Looper.getMainLooper())
            )
        } catch (_: Exception) {
            bitmap.recycle()
            onResult(null)
        }
    }
}

object RtspLoadControlFactory {
    // Strictly satisfies Media3 invariants:
    // minBufferMs (1000) >= bufferForPlaybackAfterRebufferMs (500) >= bufferForPlaybackMs (250)
    // maxBufferMs (3000) >= minBufferMs (1000)
    const val MIN_BUFFER_MS = 1000
    const val MAX_BUFFER_MS = 3000
    const val BUFFER_FOR_PLAYBACK_MS = 250
    const val BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS = 500

    @OptIn(UnstableApi::class)
    fun create(): DefaultLoadControl = DefaultLoadControl.Builder()
        .setBufferDurationsMs(
            MIN_BUFFER_MS,
            MAX_BUFFER_MS,
            BUFFER_FOR_PLAYBACK_MS,
            BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS
        )
        .build()
}

@Composable
fun KeepScreenOnEffect(enabled: Boolean) {
    val context = LocalContext.current
    DisposableEffect(enabled) {
        val window = (context as? Activity)?.window
        if (enabled) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
fun RtspPlayerView(
    rtspUrl: String,
    fallbackMainUrl: String? = null,
    isConfigured: Boolean = true,
    useTcp: Boolean,
    autoReconnect: Boolean,
    muted: Boolean,
    demoMode: Boolean,
    cameraName: String,
    brand: CameraBrand,
    cameraIp: String,
    highQuality: Boolean,
    refreshNonce: Int,
    fillFrame: Boolean = false,
    compact: Boolean = false,
    captureController: FrameCaptureController? = null,
    modifier: Modifier = Modifier
) {
    if (demoMode) {
        DemoCameraFeed(
            cameraName = cameraName,
            brand = brand,
            cameraIp = cameraIp,
            highQuality = highQuality,
            compact = compact,
            modifier = modifier
        )
        return
    }

    if (!isConfigured) {
        UnconfiguredCameraPlaceholder(
            cameraIp = cameraIp,
            brand = brand,
            compact = compact,
            modifier = modifier
        )
        return
    }

    // Dual-Engine routing:
    // Ezviz cameras (e.g. CS-C6N) commonly emit empty sprop-parameter-sets in RTSP SDP which
    // Media3 ExoPlayer rejects. Route Ezviz directly to libVLC, and auto-fallback any other
    // camera to libVLC if ExoPlayer hits an SDP/codec compatibility error!
    var forceVlcFallback by remember(rtspUrl, refreshNonce, brand) {
        mutableStateOf(brand == CameraBrand.EZVIZ)
    }

    if (forceVlcFallback) {
        VlcRtspPlayerView(
            rtspUrl = rtspUrl,
            fallbackMainUrl = fallbackMainUrl,
            useTcp = useTcp,
            autoReconnect = autoReconnect,
            muted = muted,
            cameraName = cameraName,
            cameraIp = cameraIp,
            refreshNonce = refreshNonce,
            fillFrame = fillFrame,
            compact = compact,
            captureController = captureController,
            modifier = modifier
        )
        return
    }

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var retryCounter by remember(rtspUrl, refreshNonce) { mutableIntStateOf(0) }
    var autoRetryAttempt by remember(rtspUrl, refreshNonce) { mutableIntStateOf(0) }
    var activeUrl by remember(rtspUrl, refreshNonce) { mutableStateOf(rtspUrl) }
    var activeUseTcp by remember(useTcp, rtspUrl, refreshNonce) { mutableStateOf(useTcp) }
    var isBuffering by remember(rtspUrl, refreshNonce) { mutableStateOf(true) }
    var errorMessage by remember(rtspUrl, refreshNonce) { mutableStateOf<String?>(null) }
    val localPlayerViewRef = remember { arrayOfNulls<PlayerView>(1) }

    // Smart fallback & exponential backoff auto-reconnect
    LaunchedEffect(errorMessage, autoReconnect, autoRetryAttempt) {
        if (errorMessage != null && autoReconnect && autoRetryAttempt < 3) {
            val backoffMs = (1800L * (1 shl autoRetryAttempt)).coerceAtMost(6000L)
            delay(backoffMs)
            // On retry 1: if sub-stream failed and a different main-stream exists, fall back to main-stream
            if (autoRetryAttempt == 0 && !fallbackMainUrl.isNullOrBlank() && activeUrl != fallbackMainUrl) {
                activeUrl = fallbackMainUrl
            } else if (autoRetryAttempt == 1) {
                // On retry 2: toggle TCP <-> UDP transport in case camera rejects one transport
                activeUseTcp = !activeUseTcp
            }
            autoRetryAttempt += 1
            retryCounter += 1
        }
    }

    val playerCreationResult = remember(activeUrl, activeUseTcp, refreshNonce, retryCounter) {
        runCatching {
            val loadControl = RtspLoadControlFactory.create()
            ExoPlayer.Builder(context)
                .setLoadControl(loadControl)
                .build().apply {
                    playWhenReady = true
                    volume = if (muted) 0f else 1f
                }
        }
    }
    val exoPlayer = playerCreationResult.getOrNull()

    LaunchedEffect(muted, exoPlayer) {
        runCatching { exoPlayer?.volume = if (muted) 0f else 1f }
    }

    DisposableEffect(exoPlayer, activeUrl, activeUseTcp) {
        if (exoPlayer == null) {
            isBuffering = false
            errorMessage = "Lỗi khởi tạo trình phát: ${playerCreationResult.exceptionOrNull()?.localizedMessage ?: "Không rõ"}"
            return@DisposableEffect onDispose {}
        }

        isBuffering = true
        errorMessage = null

        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    errorMessage = null
                    autoRetryAttempt = 0
                    AppLogger.i("PLAYER", "Đang phát mượt $cameraName ($cameraIp) [${if (activeUseTcp) "TCP" else "UDP"}]")
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                isBuffering = false
                val causeMsg = error.cause?.message.orEmpty()
                AppLogger.e("PLAYER", "Lỗi phát $cameraName ($cameraIp): ${error.errorCodeName} | $causeMsg | url=$activeUrl")
                if (causeMsg.contains("sprop", ignoreCase = true) ||
                    causeMsg.contains("fmtp", ignoreCase = true) ||
                    causeMsg.contains("unsupported", ignoreCase = true) ||
                    error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
                    error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED
                ) {
                    AppLogger.w("PLAYER", "Chuyển tự động $cameraName ($cameraIp) sang VLC Engine do luồng SDP/Codec không tương thích ExoPlayer")
                    forceVlcFallback = true
                    return
                }
                errorMessage = when {
                    error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ||
                        causeMsg.contains("401") ->
                        "Sai Safety / Verification Code"
                    causeMsg.contains("404") ->
                        "Sai đường dẫn RTSP ($cameraIp)"
                    error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                        error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                        "Không kết nối được $cameraIp"
                    else ->
                        "Mất tín hiệu RTSP ($cameraIp)"
                }
            }
        }

        exoPlayer.addListener(listener)

        try {
            val parsedUri = Uri.parse(activeUrl)
            val mediaItem = MediaItem.fromUri(parsedUri)
            val mediaSource = RtspMediaSource.Factory()
                .setForceUseRtpTcp(activeUseTcp)
                .setTimeoutMs(8000L)
                .createMediaSource(mediaItem)
            exoPlayer.setMediaSource(mediaSource)
            exoPlayer.prepare()
        } catch (e: Exception) {
            isBuffering = false
            errorMessage = "Không mở được luồng RTSP (${e.localizedMessage ?: "URL lỗi"})"
        }

        val lifecycleObserver = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_PAUSE -> runCatching { exoPlayer.pause() }
                Lifecycle.Event.ON_RESUME -> if (errorMessage == null) runCatching { exoPlayer.play() }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)

        onDispose {
            runCatching { lifecycleOwner.lifecycle.removeObserver(lifecycleObserver) }
            runCatching { localPlayerViewRef[0]?.player = null }
            captureController?.playerViewRef = null
            runCatching { exoPlayer.removeListener(listener) }
            runCatching { exoPlayer.stop() }
            runCatching { exoPlayer.release() }
        }
    }

    Box(
        modifier = modifier.background(Color(0xFF05080F)),
        contentAlignment = Alignment.Center
    ) {
        if (exoPlayer != null) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        resizeMode = if (fillFrame) {
                            AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        } else {
                            AspectRatioFrameLayout.RESIZE_MODE_FIT
                        }
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        player = exoPlayer
                        localPlayerViewRef[0] = this
                        captureController?.playerViewRef = this
                    }
                },
                update = { view ->
                    if (view.player !== exoPlayer) {
                        view.player = exoPlayer
                    }
                    view.resizeMode = if (fillFrame) {
                        AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    } else {
                        AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                    localPlayerViewRef[0] = view
                    captureController?.playerViewRef = view
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        if (isBuffering && errorMessage == null) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(
                    modifier = Modifier.size(if (compact) 18.dp else 26.dp),
                    strokeWidth = 2.5.dp,
                    color = PrimaryCyan
                )
                if (!compact) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (autoRetryAttempt > 0) {
                            "Đang kết nối lại ($autoRetryAttempt/3)..."
                        } else {
                            "Đang kết nối $cameraIp..."
                        },
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 11.sp
                    )
                }
            }
        }

        if (errorMessage != null) {
            val isAutoRetrying = autoReconnect && autoRetryAttempt < 3
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xD9070B14))
                    .padding(if (compact) 4.dp else 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Default.VideocamOff,
                    contentDescription = null,
                    tint = if (isAutoRetrying) ImouAmber else AlertRed,
                    modifier = Modifier.size(if (compact) 18.dp else 24.dp)
                )
                if (!compact) {
                    Spacer(Modifier.height(5.dp))
                    Text(
                        text = if (isAutoRetrying) {
                            "${errorMessage!!}\nTự thử lại (${autoRetryAttempt + 1}/3)..."
                        } else {
                            errorMessage!!
                        },
                        color = Color.White,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        textAlign = TextAlign.Center,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!isAutoRetrying) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = {
                                autoRetryAttempt = 0
                                activeUrl = rtspUrl
                                activeUseTcp = useTcp
                                retryCounter++
                            },
                            border = BorderStroke(1.dp, PrimaryCyan.copy(alpha = 0.6f)),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Thử lại", fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UnconfiguredCameraPlaceholder(
    cameraIp: String,
    brand: CameraBrand,
    compact: Boolean,
    modifier: Modifier = Modifier
) {
    val accent = when (brand) {
        CameraBrand.IMOU -> ImouAmber
        CameraBrand.EZVIZ -> EzvizSky
        CameraBrand.ONVIF -> PrimaryCyan
    }
    Box(
        modifier = modifier.background(
            Brush.verticalGradient(listOf(Color(0xFF0E1522), Color(0xFF070B12)))
        ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Default.Lock,
                contentDescription = null,
                tint = accent.copy(alpha = 0.7f),
                modifier = Modifier.size(if (compact) 16.dp else 22.dp)
            )
            if (!compact) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Chưa nhập mã Code",
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "Vào Quét LAN hoặc tab Camera để gán",
                    color = TextSecondary,
                    fontSize = 9.sp,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
fun DemoCameraFeed(
    cameraName: String,
    brand: CameraBrand,
    cameraIp: String,
    highQuality: Boolean,
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    var clock by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        val fmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
        while (true) {
            clock = fmt.format(Date())
            delay(1000L)
        }
    }

    val pulseTransition = rememberInfiniteTransition(label = "rec_pulse")
    val recAlpha by pulseTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(900),
            repeatMode = RepeatMode.Reverse
        ),
        label = "rec_alpha"
    )

    val accent = when (brand) {
        CameraBrand.IMOU -> ImouAmber
        CameraBrand.EZVIZ -> EzvizSky
        CameraBrand.ONVIF -> PrimaryCyan
    }

    Box(
        modifier = modifier.background(
            Brush.radialGradient(
                colors = listOf(Color(0xFF152238), Color(0xFF0A111D), Color(0xFF060A12))
            )
        )
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val step = 42.dp.toPx()
            var x = step
            while (x < size.width) {
                drawLine(Color.White.copy(alpha = 0.03f), Offset(x, 0f), Offset(x, size.height), 1f)
                x += step
            }
            var y = step
            while (y < size.height) {
                drawLine(Color.White.copy(alpha = 0.03f), Offset(0f, y), Offset(size.width, y), 1f)
                y += step
            }
            val pad = 10.dp.toPx()
            val len = 12.dp.toPx()
            val stroke = 1.5.dp.toPx()
            val bracketColor = accent.copy(alpha = 0.35f)
            drawLine(bracketColor, Offset(pad, pad), Offset(pad + len, pad), stroke)
            drawLine(bracketColor, Offset(pad, pad), Offset(pad, pad + len), stroke)
            drawLine(bracketColor, Offset(size.width - pad, pad), Offset(size.width - pad - len, pad), stroke)
            drawLine(bracketColor, Offset(size.width - pad, pad), Offset(size.width - pad, pad + len), stroke)
            drawLine(bracketColor, Offset(pad, size.height - pad), Offset(pad + len, size.height - pad), stroke)
            drawLine(bracketColor, Offset(pad, size.height - pad), Offset(pad, size.height - pad - len), stroke)
            drawLine(bracketColor, Offset(size.width - pad, size.height - pad), Offset(size.width - pad - len, size.height - pad), stroke)
            drawLine(bracketColor, Offset(size.width - pad, size.height - pad), Offset(size.width - pad, size.height - pad - len), stroke)
        }

        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(start = 4.dp, end = 4.dp, bottom = if (compact) 14.dp else 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(if (compact) 24.dp else 34.dp)
                    .background(accent.copy(alpha = 0.14f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Videocam,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(if (compact) 14.dp else 19.dp)
                )
            }
            if (!compact) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (highQuality) "Direct Wi-Fi • 1080p" else "Direct Wi-Fi • SD",
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 9.sp
                )
                Text(
                    text = clock,
                    color = Color.White.copy(alpha = 0.9f),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = FontFamily.Monospace
                )
            }
        }

        if (!compact) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .background(Color(0x99000000), RoundedCornerShape(20.dp))
                    .padding(horizontal = 7.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .background(LiveGreen.copy(alpha = recAlpha), CircleShape)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "DEMO",
                    color = Color.White,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
