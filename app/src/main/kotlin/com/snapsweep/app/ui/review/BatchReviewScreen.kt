package com.snapsweep.app.ui.review

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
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
import com.snapsweep.app.ui.common.AppIcons
import com.snapsweep.app.ui.common.sharePhoto
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.snapsweep.app.domain.PhotoItem
import com.snapsweep.app.domain.formatFileSize
import com.snapsweep.app.domain.formatPhotoDate
import com.snapsweep.app.ui.theme.AmoledBlack
import com.snapsweep.app.ui.theme.KeepGreen
import com.snapsweep.app.ui.theme.SurfaceDark
import com.snapsweep.app.ui.theme.SurfaceElevated
import com.snapsweep.app.ui.theme.TextMuted
import com.snapsweep.app.ui.theme.TextPrimary
import com.snapsweep.app.ui.theme.TextSecondary
import com.snapsweep.app.ui.theme.TrashRed
import com.snapsweep.app.viewmodel.SnapSweepStage

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BatchReviewScreen(
    stage: SnapSweepStage.BatchReview,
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
            // Zero photos were swiped left in this batch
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
                        text = "All ${stage.batchCompletedCount} photos kept!",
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
                            "All ${stage.stagedItems.size} photos rescued"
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
                    text = "Tap any photo to deselect (keep) • Long-press to inspect",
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

    // Full-screen photo preview modal on long-press
    val inspected = previewPhoto
    if (inspected != null) {
        val isRescued = inspected.id in stage.rescuedIds
        ReviewPhotoPreviewDialog(
            photo = inspected,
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
    }
}

@Composable
private fun ReviewPhotoPreviewDialog(
    photo: PhotoItem,
    isRescued: Boolean,
    onToggleRescue: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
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
                    Text(
                        text = "${photo.bucketName} • ${formatFileSize(photo.sizeBytes)}",
                        color = TextSecondary,
                        fontSize = 12.sp,
                    )
                }
                IconButton(onClick = { sharePhoto(context, photo) }) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = "Share photo",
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

            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(photo.contentUriString)
                    .crossfade(false)
                    .build(),
                contentDescription = photo.displayName,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            ) {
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
                        text = if (isRescued) "Mark for Trash Again" else "Rescue & Keep This Photo",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}
