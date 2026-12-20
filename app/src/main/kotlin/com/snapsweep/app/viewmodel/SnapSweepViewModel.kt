package com.snapsweep.app.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.snapsweep.app.data.PhotoDecisionStore
import com.snapsweep.app.data.PhotoSource
import com.snapsweep.app.data.SettingsStore
import com.snapsweep.app.domain.AppSettings
import com.snapsweep.app.domain.DecisionStatus
import com.snapsweep.app.domain.FolderInfo
import com.snapsweep.app.domain.MediaFilter
import com.snapsweep.app.domain.PhotoDecision
import com.snapsweep.app.domain.PhotoItem
import com.snapsweep.app.domain.SortOrder
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface SnapSweepStage {
    data object Loading : SnapSweepStage

    data class Swiping(
        val batchQueue: List<PhotoItem>,
        val batchCompletedCount: Int,
        val batchTargetSize: Int,
        val totalRemainingCount: Int,
        val stagedCountInBatch: Int,
        val canUndo: Boolean,
    ) : SnapSweepStage {
        val currentPhoto: PhotoItem? get() = batchQueue.firstOrNull()
        val nextPhoto: PhotoItem? get() = batchQueue.getOrNull(1)
    }

    data class BatchReview(
        val stagedItems: List<PhotoItem>,
        val rescuedIds: Set<Long>,
        val batchCompletedCount: Int,
        val hasMorePhotosAfterBatch: Boolean,
        val isCommittingTrash: Boolean = false,
    ) : SnapSweepStage {
        val selectedForTrash: List<PhotoItem>
            get() = stagedItems.filterNot { it.id in rescuedIds }
        val totalTrashBytes: Long
            get() = selectedForTrash.sumOf { it.sizeBytes }
    }

    data class AllCaughtUp(
        val totalReviewedKeptCount: Int,
        val hasExcludedFolders: Boolean,
        val skippedInSessionCount: Int = 0,
    ) : SnapSweepStage
}

data class SnapSweepUiState(
    val stage: SnapSweepStage = SnapSweepStage.Loading,
    val settings: AppSettings = AppSettings(),
    val folders: List<FolderInfo> = emptyList(),
    val isSettingsOpen: Boolean = false,
    val statusMessage: String? = null,
)

data class PendingTrashRequest(
    val photosToTrash: List<PhotoItem>,
    val rescuedIds: Set<Long>,
)

class SnapSweepViewModel(
    private val photoSource: PhotoSource,
    private val decisionStore: PhotoDecisionStore,
    private val settingsStore: SettingsStore,
    private val clock: () -> Long = { System.currentTimeMillis() },
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        SnapSweepUiState(settings = settingsStore.settings.value),
    )
    val uiState: StateFlow<SnapSweepUiState> = _uiState.asStateFlow()

    private val _trashRequests = MutableSharedFlow<PendingTrashRequest>(extraBufferCapacity = 1)
    val trashRequests: SharedFlow<PendingTrashRequest> = _trashRequests.asSharedFlow()

    private sealed interface SessionAction {
        data class Decided(val mediaId: Long) : SessionAction
        data class Skipped(val photo: PhotoItem) : SessionAction
    }

    private val photoCache = LinkedHashMap<Long, PhotoItem>()
    private val skippedIds = LinkedHashSet<Long>()
    private val unreviewedBacklog = ArrayDeque<PhotoItem>()
    private val sessionActionStack = ArrayDeque<SessionAction>()
    private var pendingCommit: PendingTrashRequest? = null
    private var lastDecisionTimestamp: Long = 0L

    init {
        viewModelScope.launch {
            settingsStore.settings.collect { newSettings ->
                _uiState.update { it.copy(settings = newSettings) }
            }
        }
    }

    fun loadPhotos() {
        viewModelScope.launch {
            _uiState.update { it.copy(stage = SnapSweepStage.Loading) }
            rebuildStateFromStorage()
        }
    }

    fun swipeKeep() {
        recordTopSwipe(DecisionStatus.KEPT)
    }

    fun swipeTrash() {
        recordTopSwipe(DecisionStatus.STAGED_DELETE)
    }

    fun swipeSkip() {
        val currentStage = _uiState.value.stage as? SnapSweepStage.Swiping ?: return
        val photo = currentStage.batchQueue.firstOrNull() ?: return

        photoCache[photo.id] = photo
        skippedIds.add(photo.id)
        sessionActionStack.addLast(SessionAction.Skipped(photo))

        val remainingQueue = currentStage.batchQueue.drop(1)
        val nextQueue = if (unreviewedBacklog.isNotEmpty()) {
            remainingQueue + unreviewedBacklog.removeFirst()
        } else {
            remainingQueue
        }
        val newTotalRemaining = (currentStage.totalRemainingCount - 1).coerceAtLeast(0)
        val settings = settingsStore.settings.value
        val newTargetSize = minOf(settings.batchSize, currentStage.batchCompletedCount + newTotalRemaining)

        if (nextQueue.isNotEmpty()) {
            _uiState.update { state ->
                state.copy(
                    stage = currentStage.copy(
                        batchQueue = nextQueue,
                        batchTargetSize = newTargetSize,
                        totalRemainingCount = newTotalRemaining,
                        canUndo = true,
                    ),
                )
            }
        } else {
            viewModelScope.launch {
                if (currentStage.batchCompletedCount > 0 || currentStage.stagedCountInBatch > 0) {
                    enterBatchReview(
                        batchCompletedCount = currentStage.batchCompletedCount,
                        hasMorePhotosAfterBatch = false,
                    )
                } else {
                    rebuildStateFromStorage()
                }
            }
        }
    }

    fun reviewSkippedItems() {
        if (skippedIds.isEmpty()) return
        skippedIds.clear()
        sessionActionStack.clear()
        viewModelScope.launch {
            rebuildStateFromStorage()
        }
    }

    private fun recordTopSwipe(status: DecisionStatus) {
        val currentStage = _uiState.value.stage as? SnapSweepStage.Swiping ?: return
        val photo = currentStage.batchQueue.firstOrNull() ?: return

        photoCache[photo.id] = photo
        sessionActionStack.addLast(SessionAction.Decided(photo.id))
        val timestamp = nextMonotonicTimestamp()
        val remainingQueue = currentStage.batchQueue.drop(1)
        val newCompleted = currentStage.batchCompletedCount + 1
        val newTotalRemaining = (currentStage.totalRemainingCount - 1).coerceAtLeast(0)
        val newStagedCount = currentStage.stagedCountInBatch +
            if (status == DecisionStatus.STAGED_DELETE) 1 else 0

        // Optimistically update UI right away so card animations stay crisp at 120Hz.
        if (remainingQueue.isNotEmpty()) {
            _uiState.update { state ->
                state.copy(
                    stage = currentStage.copy(
                        batchQueue = remainingQueue,
                        batchCompletedCount = newCompleted,
                        totalRemainingCount = newTotalRemaining,
                        stagedCountInBatch = newStagedCount,
                        canUndo = true,
                    ),
                )
            }
        }

        viewModelScope.launch {
            decisionStore.recordDecision(
                PhotoDecision(
                    mediaId = photo.id,
                    status = status,
                    inCurrentBatch = true,
                    decidedAt = timestamp,
                ),
            )
            if (remainingQueue.isEmpty()) {
                // Batch completed — transition into Batch Review.
                enterBatchReview(
                    batchCompletedCount = newCompleted,
                    hasMorePhotosAfterBatch = newTotalRemaining > 0,
                )
            }
        }
    }

    fun undoLastSwipe() {
        val stage = _uiState.value.stage
        if (stage !is SnapSweepStage.Swiping && stage !is SnapSweepStage.BatchReview) return

        val lastAction = sessionActionStack.lastOrNull()
        if (lastAction is SessionAction.Skipped) {
            sessionActionStack.removeLast()
            skippedIds.remove(lastAction.photo.id)
            val restoredPhoto = lastAction.photo
            val settings = settingsStore.settings.value

            when (stage) {
                is SnapSweepStage.Swiping -> {
                    val maxSlots = (settings.batchSize - stage.batchCompletedCount).coerceAtLeast(1)
                    val combined = listOf(restoredPhoto) + stage.batchQueue
                    val trimmedQueue = if (combined.size > maxSlots) {
                        unreviewedBacklog.addFirst(combined.last())
                        combined.dropLast(1)
                    } else {
                        combined
                    }
                    val newTotalRemaining = stage.totalRemainingCount + 1
                    val newTargetSize = minOf(settings.batchSize, stage.batchCompletedCount + newTotalRemaining)
                    _uiState.update { state ->
                        state.copy(
                            stage = stage.copy(
                                batchQueue = trimmedQueue,
                                batchTargetSize = newTargetSize,
                                totalRemainingCount = newTotalRemaining,
                                canUndo = stage.batchCompletedCount > 0 || sessionActionStack.isNotEmpty(),
                            ),
                        )
                    }
                }
                is SnapSweepStage.BatchReview -> {
                    val newTargetSize = minOf(settings.batchSize, stage.batchCompletedCount + 1)
                        .coerceAtLeast(stage.batchCompletedCount + 1)
                    _uiState.update { state ->
                        state.copy(
                            stage = SnapSweepStage.Swiping(
                                batchQueue = listOf(restoredPhoto),
                                batchCompletedCount = stage.batchCompletedCount,
                                batchTargetSize = newTargetSize,
                                totalRemainingCount = 1,
                                stagedCountInBatch = stage.stagedItems.size,
                                canUndo = stage.batchCompletedCount > 0 || sessionActionStack.isNotEmpty(),
                            ),
                        )
                    }
                }
            }
            return
        }

        if (lastAction is SessionAction.Decided) {
            sessionActionStack.removeLast()
        }

        viewModelScope.launch {
            val currentBatch = decisionStore.getCurrentBatchDecisions()
            val latest = currentBatch.firstOrNull() ?: return@launch
            decisionStore.deleteDecision(latest.mediaId)

            val restoredPhoto = photoCache[latest.mediaId]
                ?: photoSource.queryPhotosByIds(listOf(latest.mediaId))[latest.mediaId]

            if (restoredPhoto == null) {
                // Photo was deleted externally; rebuild cleanly.
                rebuildStateFromStorage()
                return@launch
            }

            photoCache[restoredPhoto.id] = restoredPhoto
            val updatedBatch = currentBatch.drop(1)
            val newCompletedCount = updatedBatch.size
            val newStagedCount = updatedBatch.count { it.status == DecisionStatus.STAGED_DELETE }
            val hasUndoableHistory = newCompletedCount > 0 || sessionActionStack.isNotEmpty()

            when (stage) {
                is SnapSweepStage.Swiping -> {
                    val newQueue = listOf(restoredPhoto) + stage.batchQueue
                    _uiState.update { state ->
                        state.copy(
                            stage = stage.copy(
                                batchQueue = newQueue,
                                batchCompletedCount = newCompletedCount,
                                totalRemainingCount = stage.totalRemainingCount + 1,
                                stagedCountInBatch = newStagedCount,
                                canUndo = hasUndoableHistory,
                            ),
                        )
                    }
                }
                is SnapSweepStage.BatchReview -> {
                    val settings = settingsStore.settings.value
                    val remainingTotal = (if (stage.hasMorePhotosAfterBatch) 1 else 0) + 1
                    _uiState.update { state ->
                        state.copy(
                            stage = SnapSweepStage.Swiping(
                                batchQueue = listOf(restoredPhoto),
                                batchCompletedCount = newCompletedCount,
                                batchTargetSize = maxOf(settings.batchSize, newCompletedCount + 1)
                                    .coerceAtMost(newCompletedCount + remainingTotal)
                                    .coerceAtLeast(newCompletedCount + 1),
                                totalRemainingCount = remainingTotal,
                                stagedCountInBatch = newStagedCount,
                                canUndo = hasUndoableHistory,
                            ),
                        )
                    }
                    // Refresh exact remaining counts in background while keeping restoredPhoto on top.
                    refreshCountsKeepingTopPhoto(restoredPhoto)
                }
            }
        }
    }

    fun toggleRescuePhoto(mediaId: Long) {
        val review = _uiState.value.stage as? SnapSweepStage.BatchReview ?: return
        if (review.isCommittingTrash) return
        val updatedRescued = if (mediaId in review.rescuedIds) {
            review.rescuedIds - mediaId
        } else {
            review.rescuedIds + mediaId
        }
        _uiState.update { it.copy(stage = review.copy(rescuedIds = updatedRescued)) }
    }

    fun commitBatchReview() {
        val review = _uiState.value.stage as? SnapSweepStage.BatchReview ?: return
        if (review.isCommittingTrash) return

        val toTrash = review.selectedForTrash
        val rescuedIds = review.rescuedIds

        if (toTrash.isEmpty()) {
            // Zero photos to trash — skip system confirmation prompt and load next batch!
            viewModelScope.launch {
                sessionActionStack.clear()
                decisionStore.finalizeCurrentBatch(
                    trashedIds = emptyList(),
                    rescuedIds = rescuedIds,
                )
                rebuildStateFromStorage()
            }
            return
        }

        val request = PendingTrashRequest(
            photosToTrash = toTrash,
            rescuedIds = rescuedIds,
        )
        pendingCommit = request
        _uiState.update { it.copy(stage = review.copy(isCommittingTrash = true)) }
        _trashRequests.tryEmit(request)
    }

    fun onTrashRequestResult(confirmed: Boolean) {
        val request = pendingCommit
        pendingCommit = null

        if (!confirmed || request == null) {
            val review = _uiState.value.stage as? SnapSweepStage.BatchReview
            if (review != null) {
                _uiState.update {
                    it.copy(
                        stage = review.copy(isCommittingTrash = false),
                        statusMessage = "Trash cancelled — nothing was deleted",
                    )
                }
            }
            return
        }

        viewModelScope.launch {
            sessionActionStack.clear()
            val trashedIds = request.photosToTrash.map { it.id }
            val freedBytes = request.photosToTrash.sumOf { it.sizeBytes }
            settingsStore.recordTrashedStats(count = trashedIds.size, freedBytes = freedBytes)
            decisionStore.finalizeCurrentBatch(
                trashedIds = trashedIds,
                rescuedIds = request.rescuedIds,
            )
            rebuildStateFromStorage()
        }
    }

    fun openSettings() {
        _uiState.update { it.copy(isSettingsOpen = true) }
        viewModelScope.launch {
            val folders = photoSource.queryFolders(settingsStore.settings.value.mediaFilter)
            _uiState.update { it.copy(folders = folders) }
        }
    }

    fun closeSettings() {
        _uiState.update { it.copy(isSettingsOpen = false) }
    }

    fun setMediaFilter(filter: MediaFilter) {
        if (settingsStore.settings.value.mediaFilter == filter) return
        settingsStore.setMediaFilter(filter)
        viewModelScope.launch {
            rebuildStateFromStorage()
        }
    }

    fun setAutoplayVideos(enabled: Boolean) {
        settingsStore.setAutoplayVideos(enabled)
    }

    fun setStartVideosMuted(muted: Boolean) {
        settingsStore.setStartVideosMuted(muted)
    }

    fun setLoopVideos(enabled: Boolean) {
        settingsStore.setLoopVideos(enabled)
    }

    fun setDefaultPlaybackSpeed(speed: Float) {
        settingsStore.setDefaultPlaybackSpeed(speed)
    }

    fun setBatchSize(size: Int) {
        settingsStore.setBatchSize(size)
        viewModelScope.launch {
            rebuildStateFromStorage()
        }
    }

    fun setSortOrder(order: SortOrder) {
        if (settingsStore.settings.value.sortOrder == order) return
        settingsStore.setSortOrder(order)
        viewModelScope.launch {
            rebuildStateFromStorage()
        }
    }

    fun toggleFolderIncluded(bucketId: String) {
        settingsStore.toggleBucketExcluded(bucketId)
        viewModelScope.launch {
            rebuildStateFromStorage()
        }
    }

    fun selectAllFolders() {
        settingsStore.setExcludedBucketIds(emptySet())
        viewModelScope.launch {
            rebuildStateFromStorage()
        }
    }

    fun deselectAllFolders() {
        val allBucketIds = _uiState.value.folders.map { it.bucketId }.toSet()
        settingsStore.setExcludedBucketIds(allBucketIds)
        viewModelScope.launch {
            rebuildStateFromStorage()
        }
    }

    fun resetReviewedHistory() {
        viewModelScope.launch {
            decisionStore.clearAll()
            photoCache.clear()
            skippedIds.clear()
            unreviewedBacklog.clear()
            sessionActionStack.clear()
            _uiState.update { it.copy(isSettingsOpen = false, statusMessage = "Reviewed history reset") }
            rebuildStateFromStorage()
        }
    }

    fun consumeStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    private suspend fun enterBatchReview(
        batchCompletedCount: Int,
        hasMorePhotosAfterBatch: Boolean,
    ) {
        val allDecisions = decisionStore.getAllDecisions()
        val stagedDecisions = allDecisions
            .filter { it.status == DecisionStatus.STAGED_DELETE }
            .sortedBy { it.decidedAt }

        val validStagedPhotos = resolveAndPruneStagedPhotos(stagedDecisions)
        _uiState.update { state ->
            state.copy(
                stage = SnapSweepStage.BatchReview(
                    stagedItems = validStagedPhotos,
                    rescuedIds = emptySet(),
                    batchCompletedCount = batchCompletedCount,
                    hasMorePhotosAfterBatch = hasMorePhotosAfterBatch,
                    isCommittingTrash = false,
                ),
            )
        }
    }

    private suspend fun rebuildStateFromStorage() {
        val settings = settingsStore.settings.value
        val folders = photoSource.queryFolders(settings.mediaFilter)
        val matchingPhotos = photoSource.queryPhotos(
            sortOrder = settings.sortOrder,
            excludedBucketIds = settings.excludedBucketIds,
            mediaFilter = settings.mediaFilter,
        )
        matchingPhotos.forEach { photoCache[it.id] = it }

        val allDecisions = decisionStore.getAllDecisions()
        val stagedDecisions = allDecisions
            .filter { it.status == DecisionStatus.STAGED_DELETE }
            .sortedBy { it.decidedAt }

        val validStagedPhotos = resolveAndPruneStagedPhotos(stagedDecisions)
        val validStagedIds = validStagedPhotos.map { it.id }.toSet()
        val missingStagedIds = stagedDecisions.map { it.mediaId }.toSet() - validStagedIds

        val activeDecisions = allDecisions.filterNot { it.mediaId in missingStagedIds }
        val decidedIds = activeDecisions.map { it.mediaId }.toSet()
        val currentBatchDecisions = activeDecisions.filter { it.inCurrentBatch }
        val batchCompletedCount = currentBatchDecisions.size

        val unreviewedPhotos = matchingPhotos.filterNot { it.id in decidedIds || it.id in skippedIds }
        val skippedMatchingCount = matchingPhotos.count { it.id in skippedIds && it.id !in decidedIds }

        unreviewedBacklog.clear()
        val nextStage: SnapSweepStage = when {
            // Finished a batch (or ran out of unreviewed photos while staged deletions exist)
            batchCompletedCount >= settings.batchSize -> {
                SnapSweepStage.BatchReview(
                    stagedItems = validStagedPhotos,
                    rescuedIds = emptySet(),
                    batchCompletedCount = batchCompletedCount,
                    hasMorePhotosAfterBatch = unreviewedPhotos.isNotEmpty(),
                )
            }
            unreviewedPhotos.isEmpty() && validStagedPhotos.isNotEmpty() -> {
                SnapSweepStage.BatchReview(
                    stagedItems = validStagedPhotos,
                    rescuedIds = emptySet(),
                    batchCompletedCount = maxOf(batchCompletedCount, validStagedPhotos.size),
                    hasMorePhotosAfterBatch = false,
                )
            }
            unreviewedPhotos.isEmpty() -> {
                if (batchCompletedCount > 0) {
                    decisionStore.finalizeCurrentBatch(
                        trashedIds = emptyList(),
                        rescuedIds = emptyList(),
                    )
                }
                SnapSweepStage.AllCaughtUp(
                    totalReviewedKeptCount = activeDecisions.count { it.status == DecisionStatus.KEPT },
                    hasExcludedFolders = settings.excludedBucketIds.isNotEmpty(),
                    skippedInSessionCount = skippedMatchingCount,
                )
            }
            else -> {
                val remainingSlotsInBatch = (settings.batchSize - batchCompletedCount).coerceAtLeast(1)
                val batchQueue = unreviewedPhotos.take(remainingSlotsInBatch)
                unreviewedBacklog.addAll(unreviewedPhotos.drop(remainingSlotsInBatch))
                val targetSize = minOf(settings.batchSize, batchCompletedCount + unreviewedPhotos.size)
                SnapSweepStage.Swiping(
                    batchQueue = batchQueue,
                    batchCompletedCount = batchCompletedCount,
                    batchTargetSize = targetSize,
                    totalRemainingCount = unreviewedPhotos.size,
                    stagedCountInBatch = validStagedPhotos.size,
                    canUndo = batchCompletedCount > 0 || sessionActionStack.isNotEmpty(),
                )
            }
        }

        _uiState.update { state ->
            state.copy(
                stage = nextStage,
                settings = settings,
                folders = folders,
            )
        }
    }

    private suspend fun refreshCountsKeepingTopPhoto(topPhoto: PhotoItem) {
        val settings = settingsStore.settings.value
        val matchingPhotos = photoSource.queryPhotos(
            sortOrder = settings.sortOrder,
            excludedBucketIds = settings.excludedBucketIds,
            mediaFilter = settings.mediaFilter,
        )
        val allDecisions = decisionStore.getAllDecisions()
        val decidedIds = allDecisions.map { it.mediaId }.toSet()
        val currentBatch = allDecisions.filter { it.inCurrentBatch }
        val unreviewed = matchingPhotos.filterNot { it.id in decidedIds || it.id in skippedIds }
        val restOfUnreviewed = unreviewed.filterNot { it.id == topPhoto.id }
        val remainingSlots = (settings.batchSize - currentBatch.size - 1).coerceAtLeast(0)
        val queue = listOf(topPhoto) + restOfUnreviewed.take(remainingSlots)
        unreviewedBacklog.clear()
        unreviewedBacklog.addAll(restOfUnreviewed.drop(remainingSlots))
        val totalRemaining = 1 + restOfUnreviewed.size
        val targetSize = minOf(settings.batchSize, currentBatch.size + totalRemaining)

        _uiState.update { state ->
            state.copy(
                stage = SnapSweepStage.Swiping(
                    batchQueue = queue,
                    batchCompletedCount = currentBatch.size,
                    batchTargetSize = targetSize,
                    totalRemainingCount = totalRemaining,
                    stagedCountInBatch = allDecisions.count { it.status == DecisionStatus.STAGED_DELETE },
                    canUndo = currentBatch.isNotEmpty() || sessionActionStack.isNotEmpty(),
                ),
            )
        }
    }

    private suspend fun resolveAndPruneStagedPhotos(
        stagedDecisions: List<PhotoDecision>,
    ): List<PhotoItem> {
        if (stagedDecisions.isEmpty()) return emptyList()
        val stagedIds = stagedDecisions.map { it.mediaId }
        val existingById = photoSource.queryPhotosByIds(stagedIds)
        val missingIds = stagedIds.filterNot { it in existingById }
        if (missingIds.isNotEmpty()) {
            decisionStore.deleteDecisions(missingIds)
        }
        return stagedIds.mapNotNull { id ->
            existingById[id]?.also { photoCache[id] = it }
        }
    }

    private fun nextMonotonicTimestamp(): Long {
        val now = clock()
        val next = if (now > lastDecisionTimestamp) now else lastDecisionTimestamp + 1L
        lastDecisionTimestamp = next
        return next
    }

    class Factory(
        private val photoSource: PhotoSource,
        private val decisionStore: PhotoDecisionStore,
        private val settingsStore: SettingsStore,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SnapSweepViewModel(
                photoSource = photoSource,
                decisionStore = decisionStore,
                settingsStore = settingsStore,
            ) as T
        }
    }
}
