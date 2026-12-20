package com.snapsweep.app.ui.swipe

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.snapsweep.app.domain.AppSettings
import com.snapsweep.app.domain.PhotoItem
import com.snapsweep.app.domain.formatDuration
import com.snapsweep.app.domain.formatFileSize
import com.snapsweep.app.domain.formatPhotoDate
import com.snapsweep.app.ui.common.AppIcons
import com.snapsweep.app.ui.common.SKIP_STEP_MS
import com.snapsweep.app.ui.common.VideoControlsBar
import com.snapsweep.app.ui.common.VideoPlayerViewport
import com.snapsweep.app.ui.common.rememberVideoPlayerController
import com.snapsweep.app.ui.common.sharePhoto
import com.snapsweep.app.ui.theme.KeepGreen
import com.snapsweep.app.ui.theme.SurfaceBorder
import com.snapsweep.app.ui.theme.SurfaceDark
import com.snapsweep.app.ui.theme.TextPrimary
import com.snapsweep.app.ui.theme.TextSecondary
import com.snapsweep.app.ui.theme.TrashRed
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs

@Composable
fun SwipePhotoCard(
    photo: PhotoItem,
    isInteractive: Boolean,
    onSwipedKeep: () -> Unit,
    onSwipedTrash: () -> Unit,
    onSwipedSkip: () -> Unit = {},
    triggerSkip: Boolean = false,
    settings: AppSettings = AppSettings(),
    isPlaybackActive: Boolean = true,
    onDragProgressChanged: (Float) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var cardSize by remember { mutableStateOf(IntSize.Zero) }
    val offsetX = remember(photo.id) { Animatable(0f) }
    val offsetY = remember(photo.id) { Animatable(0f) }
    val skipAlpha = remember(photo.id) { Animatable(1f) }
    var zoomScale by remember(photo.id) { mutableFloatStateOf(1f) }
    var zoomPan by remember(photo.id) { mutableStateOf(Offset.Zero) }
    var isDismissing by remember(photo.id) { mutableStateOf(false) }

    val videoController = if (photo.isVideo && isInteractive) {
        rememberVideoPlayerController(
            video = photo,
            autoplay = settings.autoplayVideos,
            startMuted = settings.startVideosMuted,
            loop = settings.loopVideos,
            defaultSpeed = settings.defaultPlaybackSpeed,
            isActive = isPlaybackActive && !isDismissing,
        )
    } else {
        null
    }

    val widthPx = cardSize.width.toFloat().coerceAtLeast(1f)
    val heightPx = cardSize.height.toFloat().coerceAtLeast(1f)
    val swipeThreshold = widthPx * SWIPE_THRESHOLD_FRACTION
    val dragProgress = (offsetX.value / swipeThreshold).coerceIn(-1f, 1f)
    val skipProgress = if (
        zoomScale <= 1.02f &&
        abs(offsetX.value) <= widthPx * MIN_FLICK_DISTANCE_FRACTION &&
        offsetY.value < 0f
    ) {
        (-offsetY.value / (heightPx * SKIP_VERTICAL_THRESHOLD_FRACTION)).coerceIn(0f, 1f)
    } else {
        0f
    }
    val cardAlpha = (skipAlpha.value * (1f - skipProgress * 0.35f)).coerceIn(0f, 1f)
    val peekProgress = maxOf(abs(dragProgress), skipProgress, 1f - skipAlpha.value)

    LaunchedEffect(peekProgress) {
        if (isInteractive) {
            onDragProgressChanged(peekProgress)
        }
    }

    LaunchedEffect(triggerSkip) {
        if (triggerSkip && isInteractive && !isDismissing) {
            isDismissing = true
            zoomScale = 1f
            zoomPan = Offset.Zero
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            coroutineScope {
                launch {
                    offsetY.animateTo(
                        targetValue = -heightPx * 0.72f,
                        animationSpec = tween(durationMillis = 200),
                    )
                }
                launch {
                    skipAlpha.animateTo(
                        targetValue = 0f,
                        animationSpec = tween(durationMillis = 200),
                    )
                }
            }
            onSwipedSkip()
        }
    }

    val cardShape = RoundedCornerShape(24.dp)
    // Lift the leading edge upward toward top-right (Keep) or top-left (Trash) for natural one-handed flicks.
    val rotationDegrees = if (zoomScale <= 1.02f) -(offsetX.value / widthPx) * 10f else 0f
    val visualTranslationY = if (zoomScale <= 1.02f) {
        offsetY.value - abs(offsetX.value) * 0.22f
    } else {
        offsetY.value
    }

    val borderColor = when {
        dragProgress > 0.12f -> KeepGreen.copy(alpha = (dragProgress * 0.9f).coerceIn(0f, 1f))
        dragProgress < -0.12f -> TrashRed.copy(alpha = (-dragProgress * 0.9f).coerceIn(0f, 1f))
        else -> SurfaceBorder
    }

    val gestureModifier = if (isInteractive) {
        Modifier
            .pointerInput(photo.id, videoController) {
                detectTapGestures(
                    onTap = {
                        if (isDismissing) return@detectTapGestures
                        if (videoController != null && zoomScale <= 1.05f) {
                            videoController.togglePlayPause()
                        }
                    },
                    onDoubleTap = { tapOffset ->
                        if (isDismissing) return@detectTapGestures
                        if (zoomScale > 1.05f) {
                            zoomScale = 1f
                            zoomPan = Offset.Zero
                        } else if (videoController != null) {
                            val w = cardSize.width.toFloat().coerceAtLeast(1f)
                            when {
                                tapOffset.x < w * 0.35f -> videoController.skipBy(-SKIP_STEP_MS)
                                tapOffset.x > w * 0.65f -> videoController.skipBy(SKIP_STEP_MS)
                                else -> videoController.togglePlayPause()
                            }
                        } else {
                            zoomScale = 2.5f
                            zoomPan = Offset.Zero
                        }
                    },
                )
            }
            .pointerInput(photo.id) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = true)
                    val velocityTracker = VelocityTracker()
                    var didSwipeDrag = false
                    var usedMultiTouch = false

                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break
                        if (isDismissing) continue

                        if (pressed.size >= 2) {
                            usedMultiTouch = true
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            val newScale = (zoomScale * zoomChange).coerceIn(1f, 4f)
                            zoomScale = newScale
                            if (newScale > 1.02f) {
                                zoomPan = clampPan(zoomPan + panChange, newScale, cardSize)
                            } else {
                                zoomPan = Offset.Zero
                            }
                            if (offsetX.value != 0f || offsetY.value != 0f) {
                                scope.launch {
                                    offsetX.snapTo(0f)
                                    offsetY.snapTo(0f)
                                }
                            }
                            event.changes.forEach { it.consume() }
                        } else if (zoomScale > 1.02f) {
                            val change = pressed.first()
                            val delta = change.positionChange()
                            if (delta != Offset.Zero) {
                                zoomPan = clampPan(zoomPan + delta, zoomScale, cardSize)
                                change.consume()
                            }
                        } else if (!usedMultiTouch) {
                            val change = pressed.first()
                            val delta = change.positionChange()
                            if (delta != Offset.Zero) {
                                didSwipeDrag = true
                                velocityTracker.addPosition(change.uptimeMillis, change.position)
                                scope.launch {
                                    offsetX.snapTo(offsetX.value + delta.x)
                                    val yFactor = if (abs(delta.y) > abs(delta.x) && delta.y < 0f) 0.75f else 0.45f
                                    offsetY.snapTo(offsetY.value + delta.y * yFactor)
                                }
                                change.consume()
                            }
                        }
                    }

                    if (didSwipeDrag && !usedMultiTouch && zoomScale <= 1.02f && !isDismissing) {
                        val velocity = velocityTracker.calculateVelocity()
                        val decision = resolveSwipeDecision(
                            offsetX = offsetX.value,
                            offsetY = offsetY.value,
                            velocityX = velocity.x,
                            velocityY = velocity.y,
                            cardWidthPx = widthPx,
                            cardHeightPx = heightPx,
                        )

                        when (decision) {
                            SwipeDirection.KEEP -> {
                                isDismissing = true
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                scope.launch {
                                    coroutineScope {
                                        launch {
                                            offsetX.animateTo(
                                                targetValue = widthPx * 1.35f,
                                                animationSpec = tween(durationMillis = 165),
                                            )
                                        }
                                        launch {
                                            offsetY.animateTo(
                                                targetValue = -heightPx * 0.45f,
                                                animationSpec = tween(durationMillis = 165),
                                            )
                                        }
                                    }
                                    onSwipedKeep()
                                }
                            }
                            SwipeDirection.TRASH -> {
                                isDismissing = true
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                scope.launch {
                                    coroutineScope {
                                        launch {
                                            offsetX.animateTo(
                                                targetValue = -widthPx * 1.35f,
                                                animationSpec = tween(durationMillis = 165),
                                            )
                                        }
                                        launch {
                                            offsetY.animateTo(
                                                targetValue = -heightPx * 0.45f,
                                                animationSpec = tween(durationMillis = 165),
                                            )
                                        }
                                    }
                                    onSwipedTrash()
                                }
                            }
                            SwipeDirection.SKIP -> {
                                isDismissing = true
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                scope.launch {
                                    coroutineScope {
                                        launch {
                                            offsetY.animateTo(
                                                targetValue = -heightPx * 0.72f,
                                                animationSpec = tween(durationMillis = 200),
                                            )
                                        }
                                        launch {
                                            skipAlpha.animateTo(
                                                targetValue = 0f,
                                                animationSpec = tween(durationMillis = 200),
                                            )
                                        }
                                    }
                                    onSwipedSkip()
                                }
                            }
                            null -> {
                                scope.launch {
                                    launch {
                                        offsetX.animateTo(
                                            targetValue = 0f,
                                            animationSpec = spring(
                                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                                stiffness = Spring.StiffnessMedium,
                                            ),
                                        )
                                    }
                                    launch {
                                        offsetY.animateTo(
                                            targetValue = 0f,
                                            animationSpec = spring(
                                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                                stiffness = Spring.StiffnessMedium,
                                            ),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .onSizeChanged { cardSize = it }
            .graphicsLayer {
                translationX = offsetX.value
                translationY = visualTranslationY
                rotationZ = rotationDegrees
                alpha = cardAlpha
            }
            .clip(cardShape)
            .background(SurfaceDark)
            .border(width = 1.5.dp, color = borderColor, shape = cardShape)
            .then(gestureModifier),
    ) {
        if (videoController != null) {
            VideoPlayerViewport(
                video = photo,
                controller = videoController,
                zoomScale = zoomScale,
                zoomPan = zoomPan,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            AsyncImage(
                model = remember(photo.contentUriString) {
                    ImageRequest.Builder(context)
                        .data(photo.contentUriString)
                        .crossfade(false)
                        .build()
                },
                contentDescription = photo.displayName,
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

        // Subtle video badge on top-left when not swiping (helps distinguish videos on peek cards too)
        if (photo.isVideo && abs(dragProgress) <= 0.15f) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(14.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.65f))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    imageVector = AppIcons.Videocam,
                    contentDescription = "Video",
                    tint = TextPrimary,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = formatDuration(photo.durationMillis),
                    color = TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        // Subtle swipe tint overlay
        if (abs(dragProgress) > 0.08f) {
            val tint = if (dragProgress > 0f) KeepGreen else TrashRed
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(tint.copy(alpha = (abs(dragProgress) * 0.16f).coerceIn(0f, 0.20f))),
            )
        }

        // KEEP stamp (top-left when dragging right)
        if (dragProgress > 0.15f) {
            SwipeStampBadge(
                label = "KEEP",
                color = KeepGreen,
                alpha = ((dragProgress - 0.15f) / 0.55f).coerceIn(0f, 1f),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(24.dp)
                    .rotate(-12f),
            )
        }

        // TRASH stamp (top-right when dragging left)
        if (dragProgress < -0.15f) {
            SwipeStampBadge(
                label = "TRASH",
                color = TrashRed,
                alpha = ((-dragProgress - 0.15f) / 0.55f).coerceIn(0f, 1f),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(24.dp)
                    .rotate(12f),
            )
        }

        // SKIP stamp (top-center when swiping straight up or tapping Skip)
        val skipBadgeAlpha = maxOf(
            ((skipProgress - 0.18f) / 0.55f).coerceIn(0f, 1f),
            if (isDismissing && skipAlpha.value < 0.99f) 1f else 0f,
        )
        if (skipBadgeAlpha > 0f && abs(dragProgress) <= 0.15f) {
            SwipeStampBadge(
                label = "SKIP",
                color = TextPrimary,
                alpha = skipBadgeAlpha,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 24.dp),
            )
        }

        // Zoom indicator pill (tap or double-tap to reset)
        if (zoomScale > 1.05f) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 16.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .clickable {
                        zoomScale = 1f
                        zoomPan = Offset.Zero
                    }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    text = String.format(Locale.US, "%.1fx • Tap to reset", zoomScale),
                    color = TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        // Bottom stack: video player controls (for active videos) + metadata bar with quick Share button
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.78f),
                            Color.Black.copy(alpha = 0.94f),
                        ),
                    ),
                ),
        ) {
            if (videoController != null) {
                VideoControlsBar(controller = videoController)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = 18.dp,
                        end = 18.dp,
                        top = if (videoController != null) 4.dp else 14.dp,
                        bottom = 14.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = formatPhotoDate(photo.dateTakenMillis),
                        color = TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = photo.bucketName,
                            color = TextSecondary,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (photo.isVideo && photo.durationMillis > 0L) {
                            Text(text = "•", color = TextSecondary, fontSize = 13.sp)
                            Text(
                                text = formatDuration(photo.durationMillis),
                                color = TextSecondary,
                                fontSize = 13.sp,
                                maxLines = 1,
                            )
                        }
                        Text(text = "•", color = TextSecondary, fontSize = 13.sp)
                        Text(
                            text = formatFileSize(photo.sizeBytes),
                            color = TextSecondary,
                            fontSize = 13.sp,
                            maxLines = 1,
                        )
                    }
                }

                if (isInteractive) {
                    IconButton(
                        onClick = { sharePhoto(context, photo) },
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.14f)),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = if (photo.isVideo) "Share video" else "Share photo",
                            tint = TextPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SwipeStampBadge(
    label: String,
    color: Color,
    alpha: Float,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .graphicsLayer { this.alpha = alpha }
            .clip(RoundedCornerShape(10.dp))
            .background(Color.Black.copy(alpha = 0.65f))
            .border(width = 2.5.dp, color = color, shape = RoundedCornerShape(10.dp))
            .padding(horizontal = 14.dp, vertical = 6.dp),
    ) {
        Text(
            text = label,
            color = color,
            fontSize = 22.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 2.sp,
        )
    }
}

internal enum class SwipeDirection {
    KEEP,
    TRASH,
    SKIP,
}

private const val SWIPE_THRESHOLD_FRACTION = 0.22f
private const val MIN_FLICK_DISTANCE_FRACTION = 0.08f
private const val SKIP_VERTICAL_THRESHOLD_FRACTION = 0.18f
private const val SKIP_MIN_FLICK_VERTICAL_FRACTION = 0.06f
private const val FLICK_VELOCITY_THRESHOLD_PX = 650f

internal fun resolveSwipeDecision(
    offsetX: Float,
    offsetY: Float,
    velocityX: Float,
    velocityY: Float,
    cardWidthPx: Float,
    cardHeightPx: Float = cardWidthPx * 1.5f,
): SwipeDirection? {
    if (cardWidthPx <= 0f || cardHeightPx <= 0f) return null
    val swipeThreshold = cardWidthPx * SWIPE_THRESHOLD_FRACTION
    val minFlickDistance = cardWidthPx * MIN_FLICK_DISTANCE_FRACTION
    val isUpwardDiagonalFlick = velocityY < -FLICK_VELOCITY_THRESHOLD_PX && offsetY < -minFlickDistance
    val isStraightUpSkip = abs(offsetX) <= minFlickDistance && (
        offsetY < -(cardHeightPx * SKIP_VERTICAL_THRESHOLD_FRACTION) ||
            (velocityY < -FLICK_VELOCITY_THRESHOLD_PX && offsetY < -(cardHeightPx * SKIP_MIN_FLICK_VERTICAL_FRACTION))
        )
    return when {
        offsetX > swipeThreshold ||
            (velocityX > FLICK_VELOCITY_THRESHOLD_PX && offsetX > minFlickDistance) ||
            (isUpwardDiagonalFlick && offsetX > minFlickDistance) -> SwipeDirection.KEEP
        offsetX < -swipeThreshold ||
            (velocityX < -FLICK_VELOCITY_THRESHOLD_PX && offsetX < -minFlickDistance) ||
            (isUpwardDiagonalFlick && offsetX < -minFlickDistance) -> SwipeDirection.TRASH
        isStraightUpSkip -> SwipeDirection.SKIP
        else -> null
    }
}

internal fun clampPan(pan: Offset, scale: Float, containerSize: IntSize): Offset {
    if (scale <= 1f || containerSize == IntSize.Zero) return Offset.Zero
    val maxX = ((containerSize.width * scale) - containerSize.width) / 2f
    val maxY = ((containerSize.height * scale) - containerSize.height) / 2f
    return Offset(
        x = pan.x.coerceIn(-maxX, maxX),
        y = pan.y.coerceIn(-maxY, maxY),
    )
}
