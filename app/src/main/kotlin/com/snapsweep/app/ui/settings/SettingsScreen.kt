package com.snapsweep.app.ui.settings

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.snapsweep.app.data.GitHubUpdateChecker
import com.snapsweep.app.data.ReleaseInfo
import com.snapsweep.app.domain.AppSettings
import com.snapsweep.app.domain.FolderInfo
import com.snapsweep.app.domain.MediaFilter
import com.snapsweep.app.domain.SortOrder
import com.snapsweep.app.domain.formatFileSize
import com.snapsweep.app.domain.formatPlaybackSpeed
import com.snapsweep.app.ui.theme.AccentWhite
import com.snapsweep.app.ui.theme.AmoledBlack
import com.snapsweep.app.ui.theme.KeepGreen
import com.snapsweep.app.ui.theme.SurfaceBorder
import com.snapsweep.app.ui.theme.SurfaceDark
import com.snapsweep.app.ui.theme.SurfaceElevated
import com.snapsweep.app.ui.theme.TextPrimary
import com.snapsweep.app.ui.theme.TextSecondary
import com.snapsweep.app.ui.theme.TrashRed
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    folders: List<FolderInfo>,
    hasPhotoAccess: Boolean,
    hasVideoAccess: Boolean,
    isLimitedAccess: Boolean,
    onRequestPhotoPermission: () -> Unit,
    onRequestVideoPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onMediaFilterChange: (MediaFilter) -> Unit,
    onAutoplayVideosChange: (Boolean) -> Unit,
    onStartVideosMutedChange: (Boolean) -> Unit,
    onLoopVideosChange: (Boolean) -> Unit,
    onDefaultPlaybackSpeedChange: (Float) -> Unit,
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
    var showFoldersScreen by remember { mutableStateOf(false) }
    var sliderValue by remember(settings.batchSize) { mutableFloatStateOf(settings.batchSize.toFloat()) }

    val includedFolderCount = folders.count { it.bucketId !in settings.excludedBucketIds }

    BackHandler(enabled = showFoldersScreen) {
        showFoldersScreen = false
    }

    if (showFoldersScreen) {
        FolderSelectionScreen(
            folders = folders,
            excludedBucketIds = settings.excludedBucketIds,
            onToggleFolder = onToggleFolder,
            onSelectAllFolders = onSelectAllFolders,
            onDeselectAllFolders = onDeselectAllFolders,
            onBack = { showFoldersScreen = false },
            modifier = modifier,
        )
        return
    }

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
            // Media Type Section
            item {
                SettingsCard(title = "Media Type") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OptionChip(
                            label = "Both",
                            selected = settings.mediaFilter == MediaFilter.BOTH,
                            onClick = { onMediaFilterChange(MediaFilter.BOTH) },
                            modifier = Modifier.weight(1f),
                        )
                        OptionChip(
                            label = "Photos",
                            selected = settings.mediaFilter == MediaFilter.PHOTOS_ONLY,
                            onClick = { onMediaFilterChange(MediaFilter.PHOTOS_ONLY) },
                            modifier = Modifier.weight(1f),
                        )
                        OptionChip(
                            label = "Videos",
                            selected = settings.mediaFilter == MediaFilter.VIDEOS_ONLY,
                            onClick = { onMediaFilterChange(MediaFilter.VIDEOS_ONLY) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            // Permissions Section (separate controls for Photos & Videos access)
            item {
                SettingsCard(title = "Permissions") {
                    PermissionAccessRow(
                        title = "Photos access",
                        isGranted = hasPhotoAccess,
                        isLimited = isLimitedAccess,
                        onAllowClick = onRequestPhotoPermission,
                        onManageClick = onOpenAppSettings,
                    )
                    HorizontalDivider(color = SurfaceBorder)
                    PermissionAccessRow(
                        title = "Videos access",
                        isGranted = hasVideoAccess,
                        isLimited = isLimitedAccess,
                        onAllowClick = onRequestVideoPermission,
                        onManageClick = onOpenAppSettings,
                    )
                }
            }

            // Video Playback Section (shown when videos are enabled)
            if (settings.mediaFilter != MediaFilter.PHOTOS_ONLY) {
                item {
                    SettingsCard(title = "Video Playback") {
                        SettingsSwitchRow(
                            title = "Autoplay videos",
                            subtitle = "Start playing as soon as a video card appears",
                            checked = settings.autoplayVideos,
                            onCheckedChange = onAutoplayVideosChange,
                        )
                        HorizontalDivider(color = SurfaceBorder)
                        SettingsSwitchRow(
                            title = "Start videos muted",
                            subtitle = "Tap the volume icon on any card to unmute",
                            checked = settings.startVideosMuted,
                            onCheckedChange = onStartVideosMutedChange,
                        )
                        HorizontalDivider(color = SurfaceBorder)
                        SettingsSwitchRow(
                            title = "Loop videos",
                            subtitle = "Replay automatically when playback ends",
                            checked = settings.loopVideos,
                            onCheckedChange = onLoopVideosChange,
                        )
                        HorizontalDivider(color = SurfaceBorder)
                        Text(
                            text = "Default playback speed",
                            color = TextSecondary,
                            fontSize = 13.sp,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            AppSettings.PLAYBACK_SPEEDS.forEach { speed ->
                                OptionChip(
                                    label = formatPlaybackSpeed(speed),
                                    selected = settings.defaultPlaybackSpeed == speed,
                                    onClick = { onDefaultPlaybackSpeedChange(speed) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }

            // Batch Size Section
            item {
                SettingsCard(title = "Batch Size") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Items per batch before review",
                            color = TextSecondary,
                            fontSize = 13.sp,
                        )
                        Text(
                            text = "${sliderValue.roundToInt()} items",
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
                SettingsCard(title = "Sort Order") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OptionChip(
                            label = "Newest first",
                            selected = settings.sortOrder == SortOrder.NEWEST_FIRST,
                            onClick = { onSortOrderChange(SortOrder.NEWEST_FIRST) },
                            modifier = Modifier.weight(1f),
                        )
                        OptionChip(
                            label = "Oldest first",
                            selected = settings.sortOrder == SortOrder.OLDEST_FIRST,
                            onClick = { onSortOrderChange(SortOrder.OLDEST_FIRST) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            // Folders Section (opens dedicated folder picker screen)
            item {
                val folderSummary = when {
                    folders.isEmpty() -> "No matching media folders found"
                    includedFolderCount == folders.size -> "All ${folders.size} folders selected"
                    includedFolderCount == 0 -> "No folders selected"
                    else -> "$includedFolderCount of ${folders.size} folders selected"
                }
                SettingsCard(title = "Folders") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(SurfaceDark)
                            .clickable { showFoldersScreen = true }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Select Folders",
                                color = TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = folderSummary,
                                color = TextSecondary,
                                fontSize = 12.sp,
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = "Open folder selection",
                            tint = TextSecondary,
                        )
                    }
                }
            }

            // App Updates Section (above Reset History for quick access)
            item {
                AppUpdatesCard()
            }

            // Lifetime Stats & Reset History
            item {
                SettingsCard(title = "Progress & History") {
                    Text(
                        text = "Lifetime moved to Trash: ${settings.totalTrashedCount} items (${formatFileSize(settings.totalFreedBytes)})",
                        color = TextSecondary,
                        fontSize = 13.sp,
                    )
                    HorizontalDivider(color = SurfaceBorder)
                    Text(
                        text = "Resetting clears your reviewed history so previously kept photos and videos reappear in your swipe queue. Items already deleted or moved to Android Trash will stay deleted.",
                        color = TextSecondary,
                        fontSize = 12.sp,
                    )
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
                    text = "Previously kept photos and videos will appear in your swipe queue again. Items already moved to Android Trash are not affected.",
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
private fun FolderSelectionScreen(
    folders: List<FolderInfo>,
    excludedBucketIds: Set<String>,
    onToggleFolder: (String) -> Unit,
    onSelectAllFolders: () -> Unit,
    onDeselectAllFolders: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val includedFolderCount = folders.count { it.bucketId !in excludedBucketIds }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AmoledBlack)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back to Settings",
                        tint = TextPrimary,
                    )
                }
                Text(
                    text = "Folders ($includedFolderCount/${folders.size})",
                    color = TextPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                TextButton(onClick = onSelectAllFolders) {
                    Text("All", color = TextPrimary, fontSize = 13.sp)
                }
                TextButton(onClick = onDeselectAllFolders) {
                    Text("None", color = TextSecondary, fontSize = 13.sp)
                }
            }
        }

        if (folders.isEmpty()) {
            Text(
                text = "No matching media folders found on device.",
                color = TextSecondary,
                fontSize = 14.sp,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(folders, key = { it.bucketId }) { folder ->
                    val isIncluded = folder.bucketId !in excludedBucketIds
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
        }
    }
}

@Composable
private fun PermissionAccessRow(
    title: String,
    isGranted: Boolean,
    isLimited: Boolean,
    onAllowClick: () -> Unit,
    onManageClick: () -> Unit,
) {
    val statusText = when {
        isGranted -> "Allowed"
        isLimited -> "Selected only"
        else -> "Not allowed"
    }
    val statusColor = when {
        isGranted -> KeepGreen
        isLimited -> TextSecondary
        else -> TrashRed
    }
    val actionLabel = when {
        isGranted -> "Manage"
        isLimited -> "Allow all"
        else -> "Allow"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = statusText,
                color = statusColor,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        FilledTonalButton(
            onClick = if (isGranted) onManageClick else onAllowClick,
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = if (isGranted) SurfaceDark else AccentWhite,
                contentColor = if (isGranted) TextPrimary else AmoledBlack,
            ),
        ) {
            Text(
                text = actionLabel,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = subtitle,
                color = TextSecondary,
                fontSize = 12.sp,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = AmoledBlack,
                checkedTrackColor = KeepGreen,
                uncheckedThumbColor = TextSecondary,
                uncheckedTrackColor = SurfaceDark,
                uncheckedBorderColor = SurfaceBorder,
            ),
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
private fun OptionChip(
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

private sealed interface UpdateCheckUiState {
    data object Idle : UpdateCheckUiState
    data object Checking : UpdateCheckUiState
    data object UpToDate : UpdateCheckUiState
    data class UpdateAvailable(val release: ReleaseInfo) : UpdateCheckUiState
    data class Error(val message: String) : UpdateCheckUiState
}

@Composable
private fun AppUpdatesCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val installedVersion = remember(context) { readInstalledVersionName(context) }
    var updateState by remember { mutableStateOf<UpdateCheckUiState>(UpdateCheckUiState.Idle) }

    SettingsCard(title = "App Updates") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Installed version",
                color = TextSecondary,
                fontSize = 13.sp,
            )
            Text(
                text = "v$installedVersion",
                color = TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }

        when (val state = updateState) {
            UpdateCheckUiState.Idle -> Unit
            UpdateCheckUiState.Checking -> Unit
            UpdateCheckUiState.UpToDate -> {
                Text(
                    text = "You're on the latest version.",
                    color = KeepGreen,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
            is UpdateCheckUiState.Error -> {
                Text(
                    text = state.message,
                    color = TrashRed,
                    fontSize = 12.sp,
                )
            }
            is UpdateCheckUiState.UpdateAvailable -> {
                val release = state.release
                val sizeLabel = if (release.apkSizeBytes > 0L) {
                    " (${formatFileSize(release.apkSizeBytes)})"
                } else {
                    ""
                }
                HorizontalDivider(color = SurfaceBorder)
                Text(
                    text = "Update available: ${release.tagName}$sizeLabel",
                    color = KeepGreen,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                if (release.releaseNotes.isNotBlank()) {
                    Text(
                        text = release.releaseNotes,
                        color = TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Button(
                    onClick = {
                        runCatching {
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(release.downloadUrl))
                            context.startActivity(intent)
                        }.onFailure {
                            Toast.makeText(context, "Unable to open browser", Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = KeepGreen,
                        contentColor = AmoledBlack,
                    ),
                ) {
                    Text(
                        text = "Download Update in Browser",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        val isChecking = updateState is UpdateCheckUiState.Checking
        OutlinedButton(
            onClick = {
                if (isChecking) return@OutlinedButton
                updateState = UpdateCheckUiState.Checking
                scope.launch {
                    GitHubUpdateChecker.fetchLatestRelease()
                        .onSuccess { release ->
                            updateState = if (GitHubUpdateChecker.isNewerVersion(release.versionName, installedVersion)) {
                                UpdateCheckUiState.UpdateAvailable(release)
                            } else {
                                UpdateCheckUiState.UpToDate
                            }
                        }
                        .onFailure {
                            updateState = UpdateCheckUiState.Error(
                                "Couldn't check for updates. Check your internet connection and try again.",
                            )
                        }
                }
            },
            enabled = !isChecking,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
        ) {
            if (isChecking) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = TextPrimary,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Checking…",
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
            } else {
                Text(
                    text = "Check for Updates",
                    color = AccentWhite,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

private fun readInstalledVersionName(context: Context): String {
    return runCatching {
        val pm = context.packageManager
        val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(context.packageName, 0)
        }
        pkgInfo.versionName ?: "1.0.0"
    }.getOrDefault("1.0.0")
}
