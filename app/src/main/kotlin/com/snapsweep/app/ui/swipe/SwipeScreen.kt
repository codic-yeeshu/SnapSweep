package com.snapsweep.app.ui.swipe

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Settings
import com.snapsweep.app.ui.common.AppIcons
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.imageLoader
import coil.request.ImageRequest
import com.snapsweep.app.domain.AppSettings
import com.snapsweep.app.ui.theme.AmoledBlack
import com.snapsweep.app.ui.theme.SurfaceBorder
import com.snapsweep.app.ui.theme.SurfaceElevated
import com.snapsweep.app.ui.theme.TextMuted
import com.snapsweep.app.ui.theme.TextPrimary
import com.snapsweep.app.ui.theme.TextSecondary
import com.snapsweep.app.ui.theme.TrashRed
import com.snapsweep.app.viewmodel.SnapSweepStage
import java.text.NumberFormat

@Composable
fun SwipeScreen(
    stage: SnapSweepStage.Swiping,
    settings: AppSettings,
    isPlaybackActive: Boolean,
    isLimitedPhotoAccess: Boolean,
    needsVideoPermission: Boolean,
    onRequestFullPhotoAccess: () -> Unit,
    onRequestVideoPermission: () -> Unit,
    onSwipedKeep: () -> Unit,
    onSwipedTrash: () -> Unit,
    onSwipedSkip: () -> Unit,
    onUndo: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var topDragProgress by remember(stage.currentPhoto?.id) { mutableFloatStateOf(0f) }
    var pendingSkipPhotoId by remember(stage.currentPhoto?.id) { mutableStateOf<Long?>(null) }

    // Preload the next 3 photos into Coil's cache for zero-latency 120Hz transitions.
    LaunchedEffect(stage.batchQueue) {
        val loader = context.imageLoader
        stage.batchQueue.drop(1).take(3).forEach { nextItem ->
            val request = ImageRequest.Builder(context)
                .data(nextItem.contentUriString)
                .build()
            loader.enqueue(request)
        }
    }

    val progressFraction = if (stage.batchTargetSize > 0) {
        (stage.batchCompletedCount.toFloat() / stage.batchTargetSize.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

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
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "${stage.batchCompletedCount} / ${stage.batchTargetSize}",
                        color = TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(SurfaceElevated)
                            .padding(horizontal = 9.dp, vertical = 3.dp),
                    ) {
                        val formattedRemaining = remember(stage.totalRemainingCount) {
                            NumberFormat.getIntegerInstance().format(stage.totalRemainingCount)
                        }
                        Text(
                            text = "$formattedRemaining left",
                            color = TextSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }

            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(SurfaceElevated),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = "Settings",
                    tint = TextPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        // Sleek batch progress bar
        LinearProgressIndicator(
            progress = { progressFraction },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .height(3.dp)
                .clip(RoundedCornerShape(50)),
            color = TextPrimary,
            trackColor = SurfaceBorder,
        )

        // Optional limited-access or missing-video-permission banner on Android 13+
        if (isLimitedPhotoAccess) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(SurfaceElevated)
                    .clickable(onClick = onRequestFullPhotoAccess)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Only selected media is visible. Tap to allow all photos & videos.",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Allow all",
                    color = TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        } else if (needsVideoPermission) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(SurfaceElevated)
                    .clickable(onClick = onRequestVideoPermission)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Video access is off. Allow video permission to include videos.",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Allow",
                    color = TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        // Main Card Deck
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            val nextPhoto = stage.nextPhoto
            if (nextPhoto != null) {
                key(nextPhoto.id) {
                    val peekScale = 0.94f + (0.06f * topDragProgress)
                    val peekAlpha = 0.55f + (0.45f * topDragProgress)
                    SwipePhotoCard(
                        photo = nextPhoto,
                        isInteractive = false,
                        settings = settings,
                        isPlaybackActive = false,
                        onSwipedKeep = {},
                        onSwipedTrash = {},
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = peekScale
                                scaleY = peekScale
                                alpha = peekAlpha
                            },
                    )
                }
            }

            val currentPhoto = stage.currentPhoto
            if (currentPhoto != null) {
                key(currentPhoto.id) {
                    SwipePhotoCard(
                        photo = currentPhoto,
                        isInteractive = true,
                        settings = settings,
                        isPlaybackActive = isPlaybackActive,
                        onSwipedKeep = onSwipedKeep,
                        onSwipedTrash = onSwipedTrash,
                        onSwipedSkip = {
                            pendingSkipPhotoId = null
                            onSwipedSkip()
                        },
                        triggerSkip = pendingSkipPhotoId == currentPhoto.id,
                        onDragProgressChanged = { topDragProgress = it },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }

        // Bottom Bar: Undo (left) • Skip (center) • Staged trash count / gesture cue (right)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilledTonalButton(
                onClick = onUndo,
                enabled = stage.canUndo && pendingSkipPhotoId == null,
                shape = RoundedCornerShape(50),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = SurfaceElevated,
                    contentColor = TextPrimary,
                    disabledContainerColor = SurfaceElevated.copy(alpha = 0.4f),
                    disabledContentColor = TextMuted,
                ),
            ) {
                Icon(
                    imageVector = AppIcons.Undo,
                    contentDescription = "Undo",
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = "Undo",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
            }

            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                FilledTonalButton(
                    onClick = {
                        val currentId = stage.currentPhoto?.id
                        if (currentId != null && pendingSkipPhotoId == null) {
                            pendingSkipPhotoId = currentId
                        }
                    },
                    enabled = stage.currentPhoto != null && pendingSkipPhotoId == null,
                    shape = RoundedCornerShape(50),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = SurfaceElevated,
                        contentColor = TextPrimary,
                        disabledContainerColor = SurfaceElevated.copy(alpha = 0.4f),
                        disabledContentColor = TextMuted,
                    ),
                ) {
                    Icon(
                        imageVector = AppIcons.SkipUp,
                        contentDescription = "Skip",
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "Skip",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }

            if (stage.stagedCountInBatch > 0) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(TrashRed.copy(alpha = 0.14f))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Delete,
                        contentDescription = null,
                        tint = TrashRed,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = "${stage.stagedCountInBatch} queued",
                        color = Color(0xFFFCA5A5),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                Text(
                    text = "← Trash • Keep →",
                    color = TextMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
    }
}
