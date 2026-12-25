package com.dahuacam.viewer.ui.components

import android.content.Context
import android.graphics.SurfaceTexture
import android.net.Uri
import android.view.TextureView
import android.view.ViewGroup
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dahuacam.viewer.logging.AppLogger
import com.dahuacam.viewer.ui.theme.AlertRed
import com.dahuacam.viewer.ui.theme.ImouAmber
import com.dahuacam.viewer.ui.theme.PrimaryCyan
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer

private object SharedLibVlc {
    private val lock = Any()
    @Volatile
    private var instance: LibVLC? = null

    val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun get(context: Context): LibVLC {
        instance?.let { return it }
        synchronized(lock) {
            instance?.let { return it }
            val args = arrayListOf(
                "--network-caching=350",
                "--live-caching=350",
                "--clock-jitter=0",
                "--clock-synchro=0",
                "--quiet"
            )
            return LibVLC(context.applicationContext, args).also { instance = it }
        }
    }
}

@Composable
fun VlcRtspPlayerView(
    rtspUrl: String,
    fallbackMainUrl: String? = null,
    useTcp: Boolean,
    autoReconnect: Boolean,
    muted: Boolean,
    cameraName: String,
    cameraIp: String,
    refreshNonce: Int,
    fillFrame: Boolean = false,
    compact: Boolean = false,
    captureController: FrameCaptureController? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var retryCounter by remember(rtspUrl, refreshNonce) { mutableIntStateOf(0) }
    var autoRetryAttempt by remember(rtspUrl, refreshNonce) { mutableIntStateOf(0) }
    var activeUrl by remember(rtspUrl, refreshNonce) { mutableStateOf(rtspUrl) }
    var activeUseTcp by remember(useTcp, rtspUrl, refreshNonce) { mutableStateOf(useTcp) }
    var isBuffering by remember(rtspUrl, refreshNonce) { mutableStateOf(true) }
    var errorMessage by remember(rtspUrl, refreshNonce) { mutableStateOf<String?>(null) }

    val textureViewHolder = remember { arrayOfNulls<TextureView>(1) }
    val mediaPlayerHolder = remember { arrayOfNulls<MediaPlayer>(1) }
    val latestUrl by rememberUpdatedState(activeUrl)
    val latestUseTcp by rememberUpdatedState(activeUseTcp)
    val latestMuted by rememberUpdatedState(muted)

    // Exponential backoff auto-reconnect with sub->main fallback & TCP<->UDP toggle
    LaunchedEffect(errorMessage, autoReconnect, autoRetryAttempt) {
        if (errorMessage != null && autoReconnect && autoRetryAttempt < 3) {
            val backoffMs = (1800L * (1 shl autoRetryAttempt)).coerceAtMost(6000L)
            delay(backoffMs)
            if (autoRetryAttempt == 0 && !fallbackMainUrl.isNullOrBlank() && activeUrl != fallbackMainUrl) {
                activeUrl = fallbackMainUrl
            } else if (autoRetryAttempt == 1) {
                activeUseTcp = !activeUseTcp
            }
            autoRetryAttempt += 1
            retryCounter += 1
        }
    }

    LaunchedEffect(muted, retryCounter) {
        runCatching {
            mediaPlayerHolder[0]?.volume = if (muted) 0 else 100
        }
    }

    DisposableEffect(activeUrl, activeUseTcp, refreshNonce, retryCounter) {
        isBuffering = true
        errorMessage = null

        val playerResult = runCatching {
            val libVlc = SharedLibVlc.get(context)
            MediaPlayer(libVlc)
        }
        val mp = playerResult.getOrNull()
        mediaPlayerHolder[0] = mp

        if (mp == null) {
            isBuffering = false
            val msg = playerResult.exceptionOrNull()?.localizedMessage ?: "Không khởi tạo được VLC"
            AppLogger.e("PLAYER", "Lỗi khởi tạo VLC Engine cho $cameraName ($cameraIp): $msg")
            errorMessage = "Lỗi VLC Engine: $msg"
            return@DisposableEffect onDispose {}
        }

        mp.videoScale = if (fillFrame) {
            MediaPlayer.ScaleType.SURFACE_FILL
        } else {
            MediaPlayer.ScaleType.SURFACE_BEST_FIT
        }
        mp.volume = if (muted) 0 else 100

        fun attachAndPlay(tv: TextureView) {
            runCatching {
                val vout = mp.vlcVout
                if (!vout.areViewsAttached()) {
                    vout.setVideoView(tv)
                    vout.attachViews()
                }
                if (tv.width > 0 && tv.height > 0) {
                    vout.setWindowSize(tv.width, tv.height)
                }
                val libVlc = SharedLibVlc.get(context)
                val media = Media(libVlc, Uri.parse(activeUrl)).apply {
                    setHWDecoderEnabled(true, false)
                    addOption(":network-caching=350")
                    addOption(":live-caching=350")
                    if (activeUseTcp) {
                        addOption(":rtsp-tcp")
                    }
                }
                mp.media = media
                media.release()
                mp.volume = if (muted) 0 else 100
                mp.play()
            }.onFailure { err ->
                isBuffering = false
                AppLogger.e("PLAYER", "[VLC] Không mở được $cameraName ($cameraIp): ${err.localizedMessage}")
                errorMessage = "Không mở được luồng ($cameraIp)"
            }
        }

        val eventListener = MediaPlayer.EventListener { event ->
            when (event.type) {
                MediaPlayer.Event.Vout, MediaPlayer.Event.Playing -> {
                    if (event.type == MediaPlayer.Event.Vout || !isBuffering) {
                        isBuffering = false
                        errorMessage = null
                        autoRetryAttempt = 0
                        mp.volume = if (muted) 0 else 100
                    }
                    if (event.type == MediaPlayer.Event.Vout) {
                        AppLogger.i("PLAYER", "[VLC] Đang phát mượt $cameraName ($cameraIp) [${if (activeUseTcp) "TCP" else "UDP"}]")
                    }
                }
                MediaPlayer.Event.Buffering -> {
                    if (event.buffering >= 98f) {
                        isBuffering = false
                    }
                }
                MediaPlayer.Event.EncounteredError -> {
                    isBuffering = false
                    AppLogger.e("PLAYER", "[VLC] Lỗi phát $cameraName ($cameraIp) | url=$activeUrl")
                    errorMessage = "Mất tín hiệu RTSP ($cameraIp)"
                }
                MediaPlayer.Event.EndReached -> {
                    isBuffering = false
                    AppLogger.w("PLAYER", "[VLC] Luồng kết thúc bất ngờ $cameraName ($cameraIp)")
                    errorMessage = "Mất kết nối ($cameraIp)"
                }
            }
        }
        mp.setEventListener(eventListener)

        // Attach immediately if TextureView is already laid out and available
        textureViewHolder[0]?.let { tv ->
            if (tv.isAvailable) {
                attachAndPlay(tv)
            }
        }

        val lifecycleObserver = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_PAUSE -> runCatching { mp.pause() }
                Lifecycle.Event.ON_RESUME -> if (errorMessage == null) runCatching { mp.play() }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)

        onDispose {
            runCatching { lifecycleOwner.lifecycle.removeObserver(lifecycleObserver) }
            runCatching { mp.setEventListener(null) }
            runCatching {
                if (mp.vlcVout.areViewsAttached()) {
                    mp.vlcVout.detachViews()
                }
            }
            if (mediaPlayerHolder[0] === mp) {
                mediaPlayerHolder[0] = null
            }
            captureController?.textureViewRef = null
            // Stop & release off main thread to prevent any UI freeze on slow RTSP sockets
            SharedLibVlc.cleanupScope.launch {
                runCatching { mp.stop() }
                runCatching { mp.release() }
            }
        }
    }

    Box(
        modifier = modifier.background(Color(0xFF05080F)),
        contentAlignment = Alignment.Center
    ) {
        AndroidView(
            factory = { ctx ->
                TextureView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                            val mp = mediaPlayerHolder[0] ?: return
                            runCatching {
                                val vout = mp.vlcVout
                                if (!vout.areViewsAttached()) {
                                    vout.setVideoView(this@apply)
                                    vout.attachViews()
                                }
                                vout.setWindowSize(width, height)
                                if (!mp.isPlaying) {
                                    val libVlc = SharedLibVlc.get(ctx)
                                    val media = Media(libVlc, Uri.parse(latestUrl)).apply {
                                        setHWDecoderEnabled(true, false)
                                        addOption(":network-caching=350")
                                        addOption(":live-caching=350")
                                        if (latestUseTcp) addOption(":rtsp-tcp")
                                    }
                                    mp.media = media
                                    media.release()
                                    mp.volume = if (latestMuted) 0 else 100
                                    mp.play()
                                }
                            }
                        }

                        override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
                            runCatching {
                                mediaPlayerHolder[0]?.vlcVout?.setWindowSize(width, height)
                            }
                        }

                        override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                            runCatching {
                                val mp = mediaPlayerHolder[0]
                                if (mp != null && mp.vlcVout.areViewsAttached()) {
                                    mp.vlcVout.detachViews()
                                }
                            }
                            return true
                        }

                        override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
                    }
                    textureViewHolder[0] = this
                    captureController?.textureViewRef = this
                }
            },
            update = { tv ->
                textureViewHolder[0] = tv
                captureController?.textureViewRef = tv
                mediaPlayerHolder[0]?.let { mp ->
                    mp.videoScale = if (fillFrame) {
                        MediaPlayer.ScaleType.SURFACE_FILL
                    } else {
                        MediaPlayer.ScaleType.SURFACE_BEST_FIT
                    }
                    if (tv.width > 0 && tv.height > 0 && mp.vlcVout.areViewsAttached()) {
                        runCatching { mp.vlcVout.setWindowSize(tv.width, tv.height) }
                    }
                }
            },
            modifier = Modifier.fillMaxSize()
        )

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
                            "Đang tải VLC • $cameraIp..."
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
