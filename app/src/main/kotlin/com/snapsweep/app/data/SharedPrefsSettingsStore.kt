package com.snapsweep.app.data

import android.content.Context
import android.content.SharedPreferences
import com.snapsweep.app.domain.AppSettings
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

    private fun readSettings(): AppSettings {
        val batchSize = prefs.getInt(KEY_BATCH_SIZE, AppSettings.DEFAULT_BATCH_SIZE)
            .coerceIn(AppSettings.MIN_BATCH_SIZE, AppSettings.MAX_BATCH_SIZE)
        val sortOrderName = prefs.getString(KEY_SORT_ORDER, SortOrder.NEWEST_FIRST.name)
        val sortOrder = runCatching { SortOrder.valueOf(sortOrderName ?: "") }
            .getOrDefault(SortOrder.NEWEST_FIRST)
        val excluded = prefs.getStringSet(KEY_EXCLUDED_BUCKETS, emptySet())?.toSet() ?: emptySet()
        val totalTrashed = prefs.getInt(KEY_TOTAL_TRASHED, 0)
        val totalFreed = prefs.getLong(KEY_TOTAL_FREED_BYTES, 0L)
        return AppSettings(
            batchSize = batchSize,
            sortOrder = sortOrder,
            excludedBucketIds = excluded,
            totalTrashedCount = totalTrashed,
            totalFreedBytes = totalFreed,
        )
    }

    companion object {
        private const val PREFS_NAME = "snapsweep_settings"
        private const val KEY_BATCH_SIZE = "batch_size"
        private const val KEY_SORT_ORDER = "sort_order"
        private const val KEY_EXCLUDED_BUCKETS = "excluded_buckets"
        private const val KEY_TOTAL_TRASHED = "total_trashed_count"
        private const val KEY_TOTAL_FREED_BYTES = "total_freed_bytes"
    }
}
