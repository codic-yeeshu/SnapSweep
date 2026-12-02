package com.snapsweep.app.ui.review

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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
import com.snapsweep.app.ui.swipe.clampPan
import com.snapsweep.app.ui.theme.AmoledBlack
import com.snapsweep.app.ui.theme.KeepGreen
import com.snapsweep.app.ui.theme.SurfaceDark
import com.snapsweep.app.ui.theme.SurfaceElevated
import com.snapsweep.app.ui.theme.TextMuted
import com.snapsweep.app.ui.theme.TextPrimary
import com.snapsweep.app.ui.theme.TextSecondary
import com.snapsweep.app.ui.theme.TrashRed
import com.snapsweep.app.viewmodel.SnapSweepStage
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BatchReviewScreen(
    stage: SnapSweepStage.BatchReview,
    settings: AppSettings,
    isAppResumed: Boolean,
    onToggleRescue: (Long) -> Unit,
    onUndoLastSwipe: () -> Unit,
    onCommitBatch: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var previewPhoto by remember { mutableStateOf<PhotoItem?>(null) }

    val selectedToTrash = stage.selectedForTrash
    val trashCount = selectedToTrash.size
    val freedSizeText = formatFileSize(stage.totalTrashBytes)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AmoledBlack)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Top Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            IconButton(
                onClick = onUndoLastSwipe,
                enabled = !stage.isCommittingTrash && stage.batchCompletedCount > 0,
            ) {
                Icon(
                    imageVector = AppIcons.Undo,
                    contentDescription = "Undo last swipe",
                    tint = if (!stage.isCommittingTrash) TextPrimary else TextMuted,
                )
            }

            Text(
                text = "Batch Review",
                color = TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
            )

            IconButton(
                onClick = onOpenSettings,
                enabled = !stage.isCommittingTrash,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = "Settings",
                    tint = TextPrimary,
                )
            }
        }

        if (stage.stagedItems.isEmpty()) {
            // Zero items were swiped left in this batch
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = KeepGreen,
                        modifier = Modifier.size(64.dp),
                    )
                    Text(
                        text = "All ${stage.batchCompletedCount} items kept!",
                        color = TextPrimary,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = "Nothing was marked for trash in this batch.",
                        color = TextSecondary,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        } else {
            // Summary banner
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(SurfaceElevated)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (trashCount == 0) {
                            "All ${stage.stagedItems.size} items rescued"
                        } else {
                            "$trashCount of ${stage.stagedItems.size} marked for trash"
                        },
                        color = TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (trashCount > 0) {
                        Text(
                            text = freedSizeText,
                            color = Color(0xFFFCA5A5),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                Text(
                    text = "Tap any item to deselect (keep) • Long-press to inspect",
                    color = TextSecondary,
                    fontSize = 12.sp,
                )
            }

            // Scrollable 3-column preview grid
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(stage.stagedItems, key = { it.id }) { photo ->
                    val isRescued = photo.id in stage.rescuedIds
                    ReviewGridTile(
                        photo = photo,
                        isRescued = isRescued,
                        onTap = { onToggleRescue(photo.id) },
                        onLongPress = { previewPhoto = photo },
                    )
                }
            }
        }

        // Sticky Bottom CTA Bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(AmoledBlack)
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            val isTrashAction = trashCount > 0
            val nextLabel = if (stage.hasMorePhotosAfterBatch) "Next Batch" else "Finish"
            val buttonLabel = if (isTrashAction) {
                "Move $trashCount to Trash ($freedSizeText) & $nextLabel"
            } else {
                "All Kept — $nextLabel"
            }

            Button(
                onClick = onCommitBatch,
                enabled = !stage.isCommittingTrash,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isTrashAction) TrashRed else KeepGreen,
                    contentColor = if (isTrashAction) Color.White else AmoledBlack,
                    disabledContainerColor = SurfaceElevated,
                    disabledContentColor = TextSecondary,
                ),
            ) {
                if (stage.isCommittingTrash) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = TextPrimary,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "Waiting for Android Trash…",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                } else {
                    Icon(
                        imageVector = if (isTrashAction) Icons.Rounded.Delete else Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = buttonLabel,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }

    // Full-screen media preview modal on long-press (photos & playable videos)
    val inspected = previewPhoto
    if (inspected != null) {
        val isRescued = inspected.id in stage.rescuedIds
        ReviewMediaPreviewDialog(
            photo = inspected,
            settings = settings,
            isAppResumed = isAppResumed,
            isRescued = isRescued,
            onToggleRescue = { onToggleRescue(inspected.id) },
            onDismiss = { previewPhoto = null },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ReviewGridTile(
    photo: PhotoItem,
    isRescued: Boolean,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
) {
    val context = LocalContext.current
    val shape = RoundedCornerShape(12.dp)
    val borderColor = if (isRescued) KeepGreen else TrashRed

    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(shape)
            .background(SurfaceDark)
            .border(width = 2.dp, color = borderColor, shape = shape)
            .combinedClickable(
                onClick = onTap,
                onLongClick = onLongPress,
            ),
    ) {
        AsyncImage(
            model = remember(photo.contentUriString) {
                ImageRequest.Builder(context)
                    .data(photo.contentUriString)
                    .size(360)
                    .crossfade(true)
                    .build()
            },
            contentDescription = photo.displayName,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = if (isRescued) 0.4f else 1f },
        )

        // Status badge in top-right corner
        if (isRescued) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(50))
                    .background(KeepGreen)
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            ) {
                Text(
                    text = "KEEP",
                    color = AmoledBlack,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(TrashRed),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Delete,
                    contentDescription = "Marked for trash",
                    tint = Color.White,
                    modifier = Modifier.size(14.dp),
                )
            }
        }

        // File size pill in bottom-left
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(5.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color.Black.copy(alpha = 0.72f))
                .padding(horizontal = 5.dp, vertical = 2.dp),
        ) {
            Text(
                text = formatFileSize(photo.sizeBytes),
                color = TextPrimary,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
            )
        }

        // Video duration pill in bottom-right
        if (photo.isVideo) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(5.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 5.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Icon(
                    imageVector = AppIcons.Play,
                    contentDescription = "Video",
                    tint = TextPrimary,
                    modifier = Modifier.size(10.dp),
                )
                Text(
                    text = formatDuration(photo.durationMillis),
                    color = TextPrimary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun ReviewMediaPreviewDialog(
    photo: PhotoItem,
    settings: AppSettings,
    isAppResumed: Boolean,
    isRescued: Boolean,
    onToggleRescue: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var zoomScale by remember(photo.id) { mutableFloatStateOf(1f) }
    var zoomPan by remember(photo.id) { mutableStateOf(Offset.Zero) }

    val videoController = if (photo.isVideo) {
        rememberVideoPlayerController(
            video = photo,
            autoplay = settings.autoplayVideos,
            startMuted = settings.startVideosMuted,
            loop = settings.loopVideos,
            defaultSpeed = settings.defaultPlaybackSpeed,
            isActive = isAppResumed,
        )
    } else {
        null
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.96f))
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f).padding(start = 6.dp)) {
                    Text(
                        text = formatPhotoDate(photo.dateTakenMillis),
                        color = TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    val subtitle = buildString {
                        append(photo.bucketName)
                        if (photo.isVideo && photo.durationMillis > 0L) {
                            append(" • ")
                            append(formatDuration(photo.durationMillis))
                        }
                        append(" • ")
                        append(formatFileSize(photo.sizeBytes))
                    }
                    Text(
                        text = subtitle,
                        color = TextSecondary,
                        fontSize = 12.sp,
                    )
                }
                IconButton(onClick = { sharePhoto(context, photo) }) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = if (photo.isVideo) "Share video" else "Share photo",
                        tint = TextPrimary,
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close preview",
                        tint = TextPrimary,
                    )
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .onSizeChanged { containerSize = it }
                    .pointerInput(photo.id, videoController) {
                        detectTapGestures(
                            onTap = {
                                if (videoController != null && zoomScale <= 1.05f) {
                                    videoController.togglePlayPause()
                                }
                            },
                            onDoubleTap = { tapOffset ->
                                if (zoomScale > 1.05f) {
                                    zoomScale = 1f
                                    zoomPan = Offset.Zero
                                } else if (videoController != null) {
                                    val w = containerSize.width.toFloat().coerceAtLeast(1f)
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
                            while (true) {
                                val event = awaitPointerEvent()
                                val pressed = event.changes.filter { it.pressed }
                                if (pressed.isEmpty()) break
                                if (pressed.size >= 2) {
                                    val newScale = (zoomScale * event.calculateZoom()).coerceIn(1f, 4f)
                                    zoomScale = newScale
                                    zoomPan = if (newScale > 1.02f) {
                                        clampPan(zoomPan + event.calculatePan(), newScale, containerSize)
                                    } else {
                                        Offset.Zero
                                    }
                                    event.changes.forEach { it.consume() }
                                } else if (zoomScale > 1.02f) {
                                    val change = pressed.first()
                                    val delta = change.positionChange()
                                    if (delta != Offset.Zero) {
                                        zoomPan = clampPan(zoomPan + delta, zoomScale, containerSize)
                                        change.consume()
                                    }
                                }
                            }
                        }
                    },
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
                        model = ImageRequest.Builder(context)
                            .data(photo.contentUriString)
                            .crossfade(false)
                            .build(),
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

                if (zoomScale > 1.05f) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 12.dp)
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
            }

            if (videoController != null) {
                VideoControlsBar(
                    controller = videoController,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            ) {
                val itemLabel = if (photo.isVideo) "Video" else "Photo"
                Button(
                    onClick = onToggleRescue,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isRescued) TrashRed else KeepGreen,
                        contentColor = if (isRescued) Color.White else AmoledBlack,
                    ),
                ) {
                    Text(
                        text = if (isRescued) "Mark for Trash Again" else "Rescue & Keep This $itemLabel",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}
