package com.snapsweep.app.domain

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow

enum class DecisionStatus {
    KEPT,
    STAGED_DELETE,
}

enum class SortOrder {
    NEWEST_FIRST,
    OLDEST_FIRST,
}

enum class MediaType {
    PHOTO,
    VIDEO,
}

enum class MediaFilter {
    BOTH,
    PHOTOS_ONLY,
    VIDEOS_ONLY,
}

data class PhotoItem(
    val id: Long,
    val contentUriString: String,
    val displayName: String,
    val dateTakenMillis: Long,
    val sizeBytes: Long,
    val bucketId: String,
    val bucketName: String,
    val width: Int = 0,
    val height: Int = 0,
    val mediaType: MediaType = MediaType.PHOTO,
    val durationMillis: Long = 0L,
) {
    val isVideo: Boolean get() = mediaType == MediaType.VIDEO
}

data class FolderInfo(
    val bucketId: String,
    val name: String,
    val photoCount: Int,
)

data class PhotoDecision(
    val mediaId: Long,
    val status: DecisionStatus,
    val inCurrentBatch: Boolean,
    val decidedAt: Long,
)

data class AppSettings(
    val batchSize: Int = DEFAULT_BATCH_SIZE,
    val sortOrder: SortOrder = SortOrder.NEWEST_FIRST,
    val excludedBucketIds: Set<String> = emptySet(),
    val totalTrashedCount: Int = 0,
    val totalFreedBytes: Long = 0L,
    val mediaFilter: MediaFilter = MediaFilter.BOTH,
    val autoplayVideos: Boolean = true,
    val startVideosMuted: Boolean = true,
    val loopVideos: Boolean = true,
    val defaultPlaybackSpeed: Float = DEFAULT_PLAYBACK_SPEED,
) {
    companion object {
        const val DEFAULT_BATCH_SIZE = 30
        const val MIN_BATCH_SIZE = 5
        const val MAX_BATCH_SIZE = 100
        const val DEFAULT_PLAYBACK_SPEED = 1.0f
        val BATCH_SIZE_PRESETS = listOf(15, 20, 30, 50, 100)
        val PLAYBACK_SPEEDS = listOf(1.0f, 1.5f, 2.0f)
    }
}

fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    val digitGroups = (ln(bytes.toDouble()) / ln(1024.0)).toInt().coerceIn(0, units.lastIndex)
    val value = bytes / 1024.0.pow(digitGroups.toDouble())
    return if (digitGroups <= 1) {
        String.format(Locale.US, "%.0f %s", value, units[digitGroups])
    } else {
        String.format(Locale.US, "%.1f %s", value, units[digitGroups])
    }
}

fun formatPhotoDate(millis: Long): String {
    if (millis <= 0L) return "Unknown date"
    val formatter = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
    return formatter.format(Date(millis))
}

fun formatDuration(millis: Long): String {
    val totalSeconds = millis.coerceAtLeast(0L) / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}

fun formatPlaybackSpeed(speed: Float): String {
    return if (speed == speed.toInt().toFloat()) {
        "${speed.toInt()}x"
    } else {
        String.format(Locale.US, "%.1fx", speed)
    }
}
