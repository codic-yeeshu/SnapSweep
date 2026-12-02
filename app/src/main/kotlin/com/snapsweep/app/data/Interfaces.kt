package com.snapsweep.app.data

import com.snapsweep.app.domain.AppSettings
import com.snapsweep.app.domain.FolderInfo
import com.snapsweep.app.domain.PhotoDecision
import com.snapsweep.app.domain.PhotoItem
import com.snapsweep.app.domain.SortOrder
import kotlinx.coroutines.flow.StateFlow

interface PhotoDecisionStore {
    suspend fun getAllDecisions(): List<PhotoDecision>
    suspend fun getCurrentBatchDecisions(): List<PhotoDecision>
    suspend fun recordDecision(decision: PhotoDecision)
    suspend fun deleteDecision(mediaId: Long)
    suspend fun deleteDecisions(mediaIds: Collection<Long>)
    suspend fun finalizeCurrentBatch(
        trashedIds: Collection<Long>,
        rescuedIds: Collection<Long>,
    )
    suspend fun clearAll()
}

interface SettingsStore {
    val settings: StateFlow<AppSettings>
    fun setBatchSize(size: Int)
    fun setSortOrder(order: SortOrder)
    fun setExcludedBucketIds(bucketIds: Set<String>)
    fun toggleBucketExcluded(bucketId: String)
    fun recordTrashedStats(count: Int, freedBytes: Long)
}

interface PhotoSource {
    suspend fun queryPhotos(
        sortOrder: SortOrder,
        excludedBucketIds: Set<String>,
    ): List<PhotoItem>

    suspend fun queryPhotosByIds(ids: Collection<Long>): Map<Long, PhotoItem>

    suspend fun queryFolders(): List<FolderInfo>
}
