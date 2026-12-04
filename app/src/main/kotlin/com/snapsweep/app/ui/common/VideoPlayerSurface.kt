package com.snapsweep.app.ui.common

import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.snapsweep.app.domain.AppSettings
import com.snapsweep.app.domain.PhotoItem
import com.snapsweep.app.domain.formatDuration
import com.snapsweep.app.domain.formatPlaybackSpeed
import com.snapsweep.app.ui.theme.AccentWhite
import com.snapsweep.app.ui.theme.SurfaceBorder
import com.snapsweep.app.ui.theme.TextPrimary
import com.snapsweep.app.ui.theme.TextSecondary
import kotlinx.coroutines.delay

@Stable
class VideoPlayerController(
    private val context: Context,
    private val uriString: String,
    initialDurationMs: Long,
    initialAutoplay: Boolean,
    initialMuted: Boolean,
    initialLoop: Boolean,
    initialSpeed: Float,
) {
    var isPrepared by mutableStateOf(false)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var hasRenderedFirstFrame by mutableStateOf(false)
        private set
    var isMuted by mutableStateOf(initialMuted)
        private set
    var isLooping by mutableStateOf(initialLoop)
        private set
    var playbackSpeed by mutableFloatStateOf(initialSpeed)
        private set
    var positionMs by mutableLongStateOf(0L)
        private set
    var durationMs by mutableLongStateOf(initialDurationMs.coerceAtLeast(0L))
        private set
    var hasError by mutableStateOf(false)
        private set
    var skipFeedback by mutableStateOf<String?>(null)
        private set
    var skipFeedbackNonce by mutableLongStateOf(0L)
        private set

    private var mediaPlayer: MediaPlayer? = null
    private var surface: Surface? = null
    private var textureView: TextureView? = null
    private var videoWidth: Int = 0
    private var videoHeight: Int = 0
    private var isActive: Boolean = true
    private var wantsToPlay: Boolean = initialAutoplay
    private var isScrubbing: Boolean = false
    private var isReleased: Boolean = false

    fun attachTextureView(view: TextureView) {
        textureView = view
        view.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                prepareWithSurface(st)
                updateTextureTransform(width, height)
            }

            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                updateTextureTransform(width, height)
            }

            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                releasePlayerOnly()
                return true
            }

            override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
        }
        val existing = view.surfaceTexture
        if (existing != null && mediaPlayer == null && !isReleased) {
            prepareWithSurface(existing)
            updateTextureTransform(view.width, view.height)
        }
    }

    fun updateActiveState(active: Boolean) {
        isActive = active
        val mp = mediaPlayer ?: return
        if (!isPrepared) return
        if (!active && mp.isPlaying) {
            runCatching { mp.pause() }
            isPlaying = false
        }
    }

    fun updateLoopSetting(loop: Boolean) {
        isLooping = loop
        val mp = mediaPlayer ?: return
        if (isPrepared) {
            runCatching { mp.isLooping = loop }
        }
    }

    fun togglePlayPause() {
        val mp = mediaPlayer
        if (mp == null || !isPrepared || hasError) {
            wantsToPlay = !wantsToPlay
            return
        }
        if (mp.isPlaying) {
            wantsToPlay = false
            runCatching { mp.pause() }
            isPlaying = false
        } else {
            wantsToPlay = true
            if (durationMs > 0L && positionMs >= durationMs - 200L) {
                runCatching { mp.seekTo(0L, MediaPlayer.SEEK_CLOSEST) }
                positionMs = 0L
            }
            startWithCurrentParams(mp)
        }
    }

    fun skipBy(deltaMs: Long) {
        val target = (positionMs + deltaMs).coerceIn(0L, durationMs.coerceAtLeast(0L))
        seekTo(target)
        val seconds = (deltaMs / 1000L).toInt()
        skipFeedback = if (seconds > 0) "+${seconds}s" else "${seconds}s"
        skipFeedbackNonce++
    }

    fun clearSkipFeedback() {
        skipFeedback = null
    }

    fun beginScrub(previewMs: Long) {
        isScrubbing = true
        positionMs = previewMs.coerceIn(0L, durationMs.coerceAtLeast(0L))
    }

    fun commitScrub(targetMs: Long) {
        isScrubbing = false
        seekTo(targetMs)
    }

    fun seekTo(targetMs: Long) {
        val clamped = targetMs.coerceIn(0L, durationMs.coerceAtLeast(0L))
        positionMs = clamped
        val mp = mediaPlayer ?: return
        if (!isPrepared) return
        runCatching { mp.seekTo(clamped, MediaPlayer.SEEK_CLOSEST) }
    }

    fun toggleMute() {
        isMuted = !isMuted
        val mp = mediaPlayer ?: return
        if (isPrepared) {
            val vol = if (isMuted) 0f else 1f
            runCatching { mp.setVolume(vol, vol) }
        }
    }

    fun cycleSpeed() {
        val speeds = AppSettings.PLAYBACK_SPEEDS
        val currentIdx = speeds.indexOfFirst { it == playbackSpeed }
        val nextSpeed = speeds[(currentIdx + 1) % speeds.size]
        playbackSpeed = nextSpeed
        val mp = mediaPlayer ?: return
        // Only apply PlaybackParams while playing; setting it while paused auto-starts on some OEMs.
        if (isPrepared && mp.isPlaying) {
            runCatching { mp.playbackParams = mp.playbackParams.setSpeed(nextSpeed) }
        }
    }

    fun syncPositionFromPlayer() {
        if (isScrubbing) return
        val mp = mediaPlayer ?: return
        if (!isPrepared) return
        runCatching {
            val current = mp.currentPosition.toLong().coerceAtLeast(0L)
            positionMs = if (durationMs > 0L) current.coerceAtMost(durationMs) else current
        }
    }

    fun release() {
        isReleased = true
        releasePlayerOnly()
        textureView?.surfaceTextureListener = null
        textureView = null
    }

    private fun prepareWithSurface(surfaceTexture: SurfaceTexture) {
        if (isReleased) return
        releasePlayerOnly()
        hasError = false
        hasRenderedFirstFrame = false
        val newSurface = Surface(surfaceTexture)
        surface = newSurface

        val mp = MediaPlayer()
        mediaPlayer = mp
        runCatching {
            mp.setSurface(newSurface)
            mp.setDataSource(context.applicationContext, Uri.parse(uriString))
            mp.setOnVideoSizeChangedListener { _, w, h ->
                videoWidth = w
                videoHeight = h
                val view = textureView ?: return@setOnVideoSizeChangedListener
                updateTextureTransform(view.width, view.height)
            }
            mp.setOnInfoListener { _, what, _ ->
                if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                    hasRenderedFirstFrame = true
                }
                false
            }
            mp.setOnCompletionListener {
                if (!isLooping) {
                    isPlaying = false
                    wantsToPlay = false
                    positionMs = durationMs
                }
            }
            mp.setOnErrorListener { _, _, _ ->
                hasError = true
                isPlaying = false
                true
            }
            mp.setOnPreparedListener { prepared ->
                if (isReleased || prepared !== mediaPlayer) return@setOnPreparedListener
                isPrepared = true
                val detectedDuration = prepared.duration.toLong()
                if (detectedDuration > 0L) {
                    durationMs = detectedDuration
                }
                videoWidth = prepared.videoWidth
                videoHeight = prepared.videoHeight
                textureView?.let { updateTextureTransform(it.width, it.height) }

                prepared.isLooping = isLooping
                val vol = if (isMuted) 0f else 1f
                prepared.setVolume(vol, vol)

                if (wantsToPlay && isActive) {
                    startWithCurrentParams(prepared)
                } else {
                    runCatching { prepared.seekTo(positionMs, MediaPlayer.SEEK_CLOSEST) }
                }
            }
            mp.prepareAsync()
        }.onFailure {
            hasError = true
            releasePlayerOnly()
        }
    }

    private fun startWithCurrentParams(mp: MediaPlayer) {
        runCatching {
            mp.start()
            if (playbackSpeed != 1.0f) {
                runCatching { mp.playbackParams = mp.playbackParams.setSpeed(playbackSpeed) }
            }
            isPlaying = true
        }.onFailure {
            hasError = true
            isPlaying = false
        }
    }

    private fun updateTextureTransform(viewWidth: Int, viewHeight: Int) {
        val view = textureView ?: return
        if (viewWidth <= 0 || viewHeight <= 0 || videoWidth <= 0 || videoHeight <= 0) return

        val viewAspect = viewWidth.toFloat() / viewHeight.toFloat()
        val videoAspect = videoWidth.toFloat() / videoHeight.toFloat()
        val scaleX: Float
        val scaleY: Float
        if (videoAspect > viewAspect) {
            scaleX = 1f
            scaleY = viewAspect / videoAspect
        } else {
            scaleX = videoAspect / viewAspect
            scaleY = 1f
        }
        val matrix = Matrix()
        matrix.setScale(scaleX, scaleY, viewWidth / 2f, viewHeight / 2f)
        view.setTransform(matrix)
    }

    private fun releasePlayerOnly() {
        isPrepared = false
        isPlaying = false
        mediaPlayer?.let { mp ->
            runCatching {
                if (mp.isPlaying) mp.stop()
            }
            runCatching { mp.reset() }
            runCatching { mp.release() }
        }
        mediaPlayer = null
        surface?.let { s -> runCatching { s.release() } }
        surface = null
    }
}

@Composable
fun rememberVideoPlayerController(
    video: PhotoItem,
    autoplay: Boolean,
    startMuted: Boolean,
    loop: Boolean,
    defaultSpeed: Float,
    isActive: Boolean,
): VideoPlayerController {
    val context = LocalContext.current
    val controller = remember(video.id) {
        VideoPlayerController(
            context = context,
            uriString = video.contentUriString,
            initialDurationMs = video.durationMillis,
            initialAutoplay = autoplay,
            initialMuted = startMuted,
            initialLoop = loop,
            initialSpeed = defaultSpeed,
        )
    }

    LaunchedEffect(controller, isActive) {
        controller.updateActiveState(isActive)
    }

    LaunchedEffect(controller, loop) {
        controller.updateLoopSetting(loop)
    }

    // Poll current playback position while playing.
    LaunchedEffect(controller, controller.isPlaying) {
        while (controller.isPlaying) {
            controller.syncPositionFromPlayer()
            delay(150L)
        }
    }

    // Auto-hide skip feedback pill shortly after double-tap or button skip.
    LaunchedEffect(controller.skipFeedbackNonce) {
        if (controller.skipFeedback != null) {
            delay(650L)
            controller.clearSkipFeedback()
        }
    }

    DisposableEffect(controller) {
        onDispose { controller.release() }
    }

    return controller
}

@Composable
fun VideoPlayerViewport(
    video: PhotoItem,
    controller: VideoPlayerController,
    zoomScale: Float,
    zoomPan: Offset,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current

    Box(modifier = modifier.fillMaxSize()) {
        AndroidView(
            factory = { ctx ->
                TextureView(ctx).apply {
                    isOpaque = false
                    controller.attachTextureView(this)
                }
            },
            update = { view ->
                // Keep the display awake only while this video is actively playing.
                view.keepScreenOn = controller.isPlaying
            },
            onRelease = { view ->
                view.keepScreenOn = false
            },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = zoomScale
                    scaleY = zoomScale
                    translationX = zoomPan.x
                    translationY = zoomPan.y
                },
        )

        // Show OS-cached thumbnail underneath/over until the first video frame renders (zero black flash).
        if (!controller.hasRenderedFirstFrame || controller.hasError) {
            AsyncImage(
                model = remember(video.contentUriString) {
                    ImageRequest.Builder(context)
                        .data(video.contentUriString)
                        .crossfade(false)
                        .build()
                },
                contentDescription = video.displayName,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = zoomScale
                        scaleY = zoomScale
                        translationX = zoomPan.x
                        translationY = zoomPan.y
                    },
            )
        }

        // Centered Play indicator when paused (tapping toggles playback).
        if (!controller.isPlaying && !controller.hasError) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.58f))
                    .clickable { controller.togglePlayPause() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = AppIcons.Play,
                    contentDescription = "Play video",
                    tint = TextPrimary,
                    modifier = Modifier.size(34.dp),
                )
            }
        }

        // Brief "-5s" / "+5s" skip overlay pill
        val skipText = controller.skipFeedback
        if (skipText != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text(
                    text = skipText,
                    color = TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
fun VideoControlsBar(
    controller: VideoPlayerController,
    modifier: Modifier = Modifier,
) {
    val totalMs = controller.durationMs.coerceAtLeast(1L)
    val sliderFraction = (controller.positionMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)

    // Consume all pointer events inside the controls bar so scrubbing/tapping never triggers a card swipe.
    Column(
        modifier = modifier
            .fillMaxWidth()
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    while (true) {
                        val event = awaitPointerEvent()
                        event.changes.forEach { it.consume() }
                        if (event.changes.none { it.pressed }) break
                    }
                }
            }
            .padding(horizontal = 14.dp, vertical = 4.dp),
    ) {
        Slider(
            value = sliderFraction,
            onValueChange = { fraction ->
                controller.beginScrub((fraction * totalMs).toLong())
            },
            onValueChangeFinished = {
                controller.commitScrub(controller.positionMs)
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp),
            colors = SliderDefaults.colors(
                thumbColor = AccentWhite,
                activeTrackColor = AccentWhite,
                inactiveTrackColor = SurfaceBorder.copy(alpha = 0.85f),
            ),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                IconButton(
                    onClick = { controller.togglePlayPause() },
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = if (controller.isPlaying) AppIcons.Pause else AppIcons.Play,
                        contentDescription = if (controller.isPlaying) "Pause" else "Play",
                        tint = TextPrimary,
                        modifier = Modifier.size(22.dp),
                    )
                }

                IconButton(
                    onClick = { controller.skipBy(-SKIP_STEP_MS) },
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = AppIcons.Replay5,
                        contentDescription = "Skip back 5 seconds",
                        tint = TextPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                }

                IconButton(
                    onClick = { controller.skipBy(SKIP_STEP_MS) },
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = AppIcons.Forward5,
                        contentDescription = "Skip forward 5 seconds",
                        tint = TextPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                }

                Spacer(Modifier.width(4.dp))
                Text(
                    text = "${formatDuration(controller.positionMs)} / ${formatDuration(controller.durationMs)}",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.14f))
                        .clickable { controller.cycleSpeed() }
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = formatPlaybackSpeed(controller.playbackSpeed),
                        color = TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                IconButton(
                    onClick = { controller.toggleMute() },
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.14f)),
                ) {
                    Icon(
                        imageVector = if (controller.isMuted) AppIcons.VolumeOff else AppIcons.VolumeUp,
                        contentDescription = if (controller.isMuted) "Unmute video" else "Mute video",
                        tint = TextPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

const val SKIP_STEP_MS = 5_000L
