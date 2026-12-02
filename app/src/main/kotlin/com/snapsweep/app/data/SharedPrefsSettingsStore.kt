package com.snapsweep.app.data

import android.content.Context
import android.content.SharedPreferences
import com.snapsweep.app.domain.AppSettings
import com.snapsweep.app.domain.MediaFilter
import com.snapsweep.app.domain.SortOrder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class SharedPrefsSettingsStore(context: Context) : SettingsStore {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(readSettings())
    override val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    override fun setBatchSize(size: Int) {
        val clamped = size.coerceIn(AppSettings.MIN_BATCH_SIZE, AppSettings.MAX_BATCH_SIZE)
        prefs.edit().putInt(KEY_BATCH_SIZE, clamped).apply()
        _settings.value = _settings.value.copy(batchSize = clamped)
    }

    override fun setSortOrder(order: SortOrder) {
        prefs.edit().putString(KEY_SORT_ORDER, order.name).apply()
        _settings.value = _settings.value.copy(sortOrder = order)
    }

    override fun setExcludedBucketIds(bucketIds: Set<String>) {
        prefs.edit().putStringSet(KEY_EXCLUDED_BUCKETS, bucketIds.toSet()).apply()
        _settings.value = _settings.value.copy(excludedBucketIds = bucketIds.toSet())
    }

    override fun toggleBucketExcluded(bucketId: String) {
        val current = _settings.value.excludedBucketIds
        val updated = if (bucketId in current) current - bucketId else current + bucketId
        setExcludedBucketIds(updated)
    }

    override fun recordTrashedStats(count: Int, freedBytes: Long) {
        if (count <= 0 && freedBytes <= 0L) return
        val newCount = _settings.value.totalTrashedCount + count.coerceAtLeast(0)
        val newBytes = _settings.value.totalFreedBytes + freedBytes.coerceAtLeast(0L)
        prefs.edit()
            .putInt(KEY_TOTAL_TRASHED, newCount)
            .putLong(KEY_TOTAL_FREED_BYTES, newBytes)
            .apply()
        _settings.value = _settings.value.copy(
            totalTrashedCount = newCount,
            totalFreedBytes = newBytes,
        )
    }

    override fun setMediaFilter(filter: MediaFilter) {
        prefs.edit().putString(KEY_MEDIA_FILTER, filter.name).apply()
        _settings.value = _settings.value.copy(mediaFilter = filter)
    }

    override fun setAutoplayVideos(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTOPLAY_VIDEOS, enabled).apply()
        _settings.value = _settings.value.copy(autoplayVideos = enabled)
    }

    override fun setStartVideosMuted(muted: Boolean) {
        prefs.edit().putBoolean(KEY_START_VIDEOS_MUTED, muted).apply()
        _settings.value = _settings.value.copy(startVideosMuted = muted)
    }

    override fun setLoopVideos(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_LOOP_VIDEOS, enabled).apply()
        _settings.value = _settings.value.copy(loopVideos = enabled)
    }

    override fun setDefaultPlaybackSpeed(speed: Float) {
        val valid = if (speed in AppSettings.PLAYBACK_SPEEDS) speed else AppSettings.DEFAULT_PLAYBACK_SPEED
        prefs.edit().putFloat(KEY_DEFAULT_PLAYBACK_SPEED, valid).apply()
        _settings.value = _settings.value.copy(defaultPlaybackSpeed = valid)
    }

    private fun readSettings(): AppSettings {
        val batchSize = prefs.getInt(KEY_BATCH_SIZE, AppSettings.DEFAULT_BATCH_SIZE)
            .coerceIn(AppSettings.MIN_BATCH_SIZE, AppSettings.MAX_BATCH_SIZE)
        val sortOrderName = prefs.getString(KEY_SORT_ORDER, SortOrder.NEWEST_FIRST.name)
        val sortOrder = runCatching { SortOrder.valueOf(sortOrderName ?: "") }
            .getOrDefault(SortOrder.NEWEST_FIRST)
        val excluded = prefs.getStringSet(KEY_EXCLUDED_BUCKETS, emptySet())?.toSet() ?: emptySet()
        val totalTrashed = prefs.getInt(KEY_TOTAL_TRASHED, 0)
        val totalFreed = prefs.getLong(KEY_TOTAL_FREED_BYTES, 0L)
        val mediaFilterName = prefs.getString(KEY_MEDIA_FILTER, MediaFilter.BOTH.name)
        val mediaFilter = runCatching { MediaFilter.valueOf(mediaFilterName ?: "") }
            .getOrDefault(MediaFilter.BOTH)
        val autoplayVideos = prefs.getBoolean(KEY_AUTOPLAY_VIDEOS, true)
        val startVideosMuted = prefs.getBoolean(KEY_START_VIDEOS_MUTED, true)
        val loopVideos = prefs.getBoolean(KEY_LOOP_VIDEOS, true)
        val rawSpeed = prefs.getFloat(KEY_DEFAULT_PLAYBACK_SPEED, AppSettings.DEFAULT_PLAYBACK_SPEED)
        val defaultPlaybackSpeed = if (rawSpeed in AppSettings.PLAYBACK_SPEEDS) {
            rawSpeed
        } else {
            AppSettings.DEFAULT_PLAYBACK_SPEED
        }
        return AppSettings(
            batchSize = batchSize,
            sortOrder = sortOrder,
            excludedBucketIds = excluded,
            totalTrashedCount = totalTrashed,
            totalFreedBytes = totalFreed,
            mediaFilter = mediaFilter,
            autoplayVideos = autoplayVideos,
            startVideosMuted = startVideosMuted,
            loopVideos = loopVideos,
            defaultPlaybackSpeed = defaultPlaybackSpeed,
        )
    }

    companion object {
        private const val PREFS_NAME = "snapsweep_settings"
        private const val KEY_BATCH_SIZE = "batch_size"
        private const val KEY_SORT_ORDER = "sort_order"
        private const val KEY_EXCLUDED_BUCKETS = "excluded_buckets"
        private const val KEY_TOTAL_TRASHED = "total_trashed_count"
        private const val KEY_TOTAL_FREED_BYTES = "total_freed_bytes"
        private const val KEY_MEDIA_FILTER = "media_filter"
        private const val KEY_AUTOPLAY_VIDEOS = "autoplay_videos"
        private const val KEY_START_VIDEOS_MUTED = "start_videos_muted"
        private const val KEY_LOOP_VIDEOS = "loop_videos"
        private const val KEY_DEFAULT_PLAYBACK_SPEED = "default_playback_speed"
    }
}
