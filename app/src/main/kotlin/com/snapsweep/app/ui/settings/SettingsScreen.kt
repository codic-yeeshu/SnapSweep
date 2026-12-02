package com.snapsweep.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.snapsweep.app.domain.AppSettings
import com.snapsweep.app.domain.FolderInfo
import com.snapsweep.app.domain.SortOrder
import com.snapsweep.app.domain.formatFileSize
import com.snapsweep.app.ui.theme.AccentWhite
import com.snapsweep.app.ui.theme.AmoledBlack
import com.snapsweep.app.ui.theme.KeepGreen
import com.snapsweep.app.ui.theme.SurfaceBorder
import com.snapsweep.app.ui.theme.SurfaceDark
import com.snapsweep.app.ui.theme.SurfaceElevated
import com.snapsweep.app.ui.theme.TextPrimary
import com.snapsweep.app.ui.theme.TextSecondary
import com.snapsweep.app.ui.theme.TrashRed
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    folders: List<FolderInfo>,
    onBatchSizeChange: (Int) -> Unit,
    onSortOrderChange: (SortOrder) -> Unit,
    onToggleFolder: (String) -> Unit,
    onSelectAllFolders: () -> Unit,
    onDeselectAllFolders: () -> Unit,
    onResetHistory: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showResetDialog by remember { mutableStateOf(false) }
    var sliderValue by remember(settings.batchSize) { mutableFloatStateOf(settings.batchSize.toFloat()) }

    val includedFolderCount = folders.count { it.bucketId !in settings.excludedBucketIds }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AmoledBlack)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Top App Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = TextPrimary,
                )
            }
            Text(
                text = "Settings",
                color = TextPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Batch Size Section
            item {
                SettingsCard(title = "Batch Size") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Photos per batch before review",
                            color = TextSecondary,
                            fontSize = 13.sp,
                        )
                        Text(
                            text = "${sliderValue.roundToInt()} photos",
                            color = TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }

                    Slider(
                        value = sliderValue,
                        onValueChange = { raw ->
                            sliderValue = ((raw / 5f).roundToInt() * 5)
                                .coerceIn(AppSettings.MIN_BATCH_SIZE, AppSettings.MAX_BATCH_SIZE)
                                .toFloat()
                        },
                        onValueChangeFinished = {
                            onBatchSizeChange(sliderValue.roundToInt())
                        },
                        valueRange = AppSettings.MIN_BATCH_SIZE.toFloat()..AppSettings.MAX_BATCH_SIZE.toFloat(),
                        steps = ((AppSettings.MAX_BATCH_SIZE - AppSettings.MIN_BATCH_SIZE) / 5) - 1,
                        colors = SliderDefaults.colors(
                            thumbColor = AccentWhite,
                            activeTrackColor = AccentWhite,
                            inactiveTrackColor = SurfaceBorder,
                        ),
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        AppSettings.BATCH_SIZE_PRESETS.forEach { preset ->
                            val selected = settings.batchSize == preset
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    sliderValue = preset.toFloat()
                                    onBatchSizeChange(preset)
                                },
                                label = { Text("$preset") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = AccentWhite,
                                    selectedLabelColor = AmoledBlack,
                                    containerColor = SurfaceDark,
                                    labelColor = TextSecondary,
                                ),
                            )
                        }
                    }
                }
            }

            // Sort Order Section
            item {
                SettingsCard(title = "Photo Order") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SortOrderChip(
                            label = "Newest first",
                            selected = settings.sortOrder == SortOrder.NEWEST_FIRST,
                            onClick = { onSortOrderChange(SortOrder.NEWEST_FIRST) },
                            modifier = Modifier.weight(1f),
                        )
                        SortOrderChip(
                            label = "Oldest first",
                            selected = settings.sortOrder == SortOrder.OLDEST_FIRST,
                            onClick = { onSortOrderChange(SortOrder.OLDEST_FIRST) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            // Folders Header
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Folders ($includedFolderCount/${folders.size})",
                        color = TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = onSelectAllFolders) {
                            Text("All", color = TextPrimary, fontSize = 13.sp)
                        }
                        TextButton(onClick = onDeselectAllFolders) {
                            Text("None", color = TextSecondary, fontSize = 13.sp)
                        }
                    }
                }
            }

            // Folder List
            if (folders.isEmpty()) {
                item {
                    Text(
                        text = "No photo folders found on device.",
                        color = TextSecondary,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 20.dp),
                    )
                }
            } else {
                items(folders, key = { it.bucketId }) { folder ->
                    val isIncluded = folder.bucketId !in settings.excludedBucketIds
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(SurfaceElevated)
                            .clickable { onToggleFolder(folder.bucketId) }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = isIncluded,
                            onCheckedChange = { onToggleFolder(folder.bucketId) },
                            colors = CheckboxDefaults.colors(
                                checkedColor = KeepGreen,
                                checkmarkColor = AmoledBlack,
                                uncheckedColor = TextSecondary,
                            ),
                        )
                        Text(
                            text = folder.name,
                            color = TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "${folder.photoCount}",
                            color = TextSecondary,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(end = 6.dp),
                        )
                    }
                }
            }

            // Lifetime Stats & Reset History
            item {
                Spacer(Modifier.height(4.dp))
                SettingsCard(title = "Progress & History") {
                    Text(
                        text = "Lifetime moved to Trash: ${settings.totalTrashedCount} photos (${formatFileSize(settings.totalFreedBytes)})",
                        color = TextSecondary,
                        fontSize = 13.sp,
                    )
                    Spacer(Modifier.height(6.dp))
                    HorizontalDivider(color = SurfaceBorder)
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = { showResetDialog = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text(
                            text = "Reset Reviewed History",
                            color = TrashRed,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            containerColor = SurfaceElevated,
            title = { Text("Reset reviewed history?", color = TextPrimary) },
            text = {
                Text(
                    text = "Previously kept photos will appear in your swipe queue again. Photos already moved to Android Trash are not affected.",
                    color = TextSecondary,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResetDialog = false
                        onResetHistory()
                    },
                ) {
                    Text("Reset", color = TrashRed, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) {
                    Text("Cancel", color = TextPrimary)
                }
            },
        )
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(SurfaceElevated)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title,
            color = TextPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
        )
        content()
    }
}

@Composable
private fun SortOrderChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                text = label,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            )
        },
        modifier = modifier,
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = AccentWhite,
            selectedLabelColor = AmoledBlack,
            containerColor = SurfaceDark,
            labelColor = TextSecondary,
        ),
    )
}
