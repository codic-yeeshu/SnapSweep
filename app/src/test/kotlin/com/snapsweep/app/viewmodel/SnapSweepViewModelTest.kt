package com.snapsweep.app.viewmodel

import com.snapsweep.app.MediaAccessState
import com.snapsweep.app.data.PhotoDecisionStore
import com.snapsweep.app.data.PhotoSource
import com.snapsweep.app.data.SettingsStore
import com.snapsweep.app.domain.AppSettings
import com.snapsweep.app.domain.DecisionStatus
import com.snapsweep.app.domain.FolderInfo
import com.snapsweep.app.domain.MediaFilter
import com.snapsweep.app.domain.MediaType
import com.snapsweep.app.domain.PhotoDecision
import com.snapsweep.app.domain.PhotoItem
import com.snapsweep.app.domain.SortOrder
import com.snapsweep.app.domain.formatDuration
import com.snapsweep.app.domain.formatPlaybackSpeed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SnapSweepViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun batchFlow_swipeReviewRescueAndCommitAdvancesToNextBatch() = runTest(testDispatcher) {
        val photos = (1L..7L).map { id ->
            makePhoto(id = id, dateMillis = id * 1000L, sizeBytes = id * 1_000_000L, bucketId = "cam", bucketName = "Camera")
        }
        val source = FakePhotoSource(photos.toMutableList())
        val decisionStore = FakePhotoDecisionStore()
        val settingsStore = FakeSettingsStore(AppSettings(batchSize = 3, sortOrder = SortOrder.NEWEST_FIRST))

        val vm = createViewModel(source, decisionStore, settingsStore)
        val emittedRequests = mutableListOf<PendingTrashRequest>()
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.trashRequests.collect { emittedRequests.add(it) }
        }

        vm.loadPhotos()
        advanceUntilIdle()

        // Newest first -> IDs 7, 6, 5 in first batch of 3
        val initialStage = vm.uiState.value.stage as SnapSweepStage.Swiping
        assertEquals(listOf(7L, 6L, 5L), initialStage.batchQueue.map { it.id })
        assertEquals(0, initialStage.batchCompletedCount)
        assertEquals(3, initialStage.batchTargetSize)
        assertEquals(7, initialStage.totalRemainingCount)

        // Keep 7, Trash 6, Trash 5
        vm.swipeKeep()
        vm.swipeTrash()
        vm.swipeTrash()
        advanceUntilIdle()

        val review = vm.uiState.value.stage as SnapSweepStage.BatchReview
        assertEquals(listOf(6L, 5L), review.stagedItems.map { it.id })
        assertEquals(11_000_000L, review.totalTrashBytes)
        assertTrue(review.hasMorePhotosAfterBatch)

        // Rescue photo 6 -> only photo 5 remains selected for trash
        vm.toggleRescuePhoto(6L)
        val updatedReview = vm.uiState.value.stage as SnapSweepStage.BatchReview
        assertEquals(listOf(5L), updatedReview.selectedForTrash.map { it.id })
        assertEquals(5_000_000L, updatedReview.totalTrashBytes)

        // Commit batch -> emits 1 Android Trash request for photo 5
        vm.commitBatchReview()
        advanceUntilIdle()
        assertEquals(1, emittedRequests.size)
        assertEquals(listOf(5L), emittedRequests.first().photosToTrash.map { it.id })

        // Simulate Android MediaStore removing trashed photo 5 + returning RESULT_OK
        source.photos.removeAll { it.id == 5L }
        vm.onTrashRequestResult(confirmed = true)
        advanceUntilIdle()

        // Stats recorded and next batch (4, 3, 2) loaded!
        assertEquals(1, settingsStore.settings.value.totalTrashedCount)
        assertEquals(5_000_000L, settingsStore.settings.value.totalFreedBytes)
        val nextBatch = vm.uiState.value.stage as SnapSweepStage.Swiping
        assertEquals(listOf(4L, 3L, 2L), nextBatch.batchQueue.map { it.id })
        assertEquals(0, nextBatch.batchCompletedCount)
        assertEquals(4, nextBatch.totalRemainingCount)

        collectJob.cancel()
    }

    @Test
    fun zeroTrashBatch_skipsSystemTrashPromptAndLoadsNextBatch() = runTest(testDispatcher) {
        val photos = (1L..5L).map { id -> makePhoto(id = id, dateMillis = id * 1000L) }
        val source = FakePhotoSource(photos.toMutableList())
        val decisionStore = FakePhotoDecisionStore()
        val settingsStore = FakeSettingsStore(AppSettings(batchSize = 2))

        val vm = createViewModel(source, decisionStore, settingsStore)
        val emittedRequests = mutableListOf<PendingTrashRequest>()
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.trashRequests.collect { emittedRequests.add(it) }
        }

        vm.loadPhotos()
        advanceUntilIdle()

        vm.swipeKeep()
        vm.swipeKeep()
        advanceUntilIdle()

        val review = vm.uiState.value.stage as SnapSweepStage.BatchReview
        assertTrue(review.stagedItems.isEmpty())

        vm.commitBatchReview()
        advanceUntilIdle()

        // No Android Trash prompt emitted, immediately advanced to next batch
        assertTrue(emittedRequests.isEmpty())
        val nextBatch = vm.uiState.value.stage as SnapSweepStage.Swiping
        assertEquals(listOf(3L, 2L), nextBatch.batchQueue.map { it.id })

        collectJob.cancel()
    }

    @Test
    fun midBatchResumeAndUndoAcrossRestart_preservesExactProgress() = runTest(testDispatcher) {
        val photos = (1L..6L).map { id -> makePhoto(id = id, dateMillis = id * 1000L) }
        val source = FakePhotoSource(photos.toMutableList())
        val decisionStore = FakePhotoDecisionStore()
        val settingsStore = FakeSettingsStore(AppSettings(batchSize = 4))

        val firstVm = createViewModel(source, decisionStore, settingsStore)
        firstVm.loadPhotos()
        advanceUntilIdle()

        // Swipe 2 of 4 (keep 6, trash 5) then "kill" app
        firstVm.swipeKeep()
        firstVm.swipeTrash()
        advanceUntilIdle()

        // Reopen app with brand-new ViewModel reading the same stores
        val resumedVm = createViewModel(source, decisionStore, settingsStore)
        resumedVm.loadPhotos()
        advanceUntilIdle()

        val resumedStage = resumedVm.uiState.value.stage as SnapSweepStage.Swiping
        assertEquals(2, resumedStage.batchCompletedCount)
        assertEquals(4, resumedStage.batchTargetSize)
        assertEquals(1, resumedStage.stagedCountInBatch)
        assertTrue(resumedStage.canUndo)
        assertEquals(listOf(4L, 3L), resumedStage.batchQueue.map { it.id })

        // Undo works even after restart and restores photo 5 to top of deck!
        resumedVm.undoLastSwipe()
        advanceUntilIdle()

        val afterUndo = resumedVm.uiState.value.stage as SnapSweepStage.Swiping
        assertEquals(1, afterUndo.batchCompletedCount)
        assertEquals(0, afterUndo.stagedCountInBatch)
        assertEquals(5L, afterUndo.currentPhoto?.id)
    }

    @Test
    fun trashCancellation_keepsReviewStateIntact() = runTest(testDispatcher) {
        val photos = (1L..2L).map { id -> makePhoto(id = id, dateMillis = id * 1000L) }
        val source = FakePhotoSource(photos.toMutableList())
        val decisionStore = FakePhotoDecisionStore()
        val settingsStore = FakeSettingsStore(AppSettings(batchSize = 2))

        val vm = createViewModel(source, decisionStore, settingsStore)
        vm.loadPhotos()
        advanceUntilIdle()

        vm.swipeTrash()
        vm.swipeKeep()
        advanceUntilIdle()

        vm.commitBatchReview()
        advanceUntilIdle()
        assertTrue((vm.uiState.value.stage as SnapSweepStage.BatchReview).isCommittingTrash)

        vm.onTrashRequestResult(confirmed = false)
        advanceUntilIdle()

        val review = vm.uiState.value.stage as SnapSweepStage.BatchReview
        assertFalse(review.isCommittingTrash)
        assertEquals(listOf(2L), review.stagedItems.map { it.id })
    }

    @Test
    fun folderFilterAndSortOrder_updatesQueueImmediately() = runTest(testDispatcher) {
        val photos = mutableListOf(
            makePhoto(id = 1L, dateMillis = 1000L, bucketId = "cam", bucketName = "Camera"),
            makePhoto(id = 2L, dateMillis = 2000L, bucketId = "wa", bucketName = "WhatsApp"),
            makePhoto(id = 3L, dateMillis = 3000L, bucketId = "cam", bucketName = "Camera"),
        )
        val source = FakePhotoSource(photos)
        val decisionStore = FakePhotoDecisionStore()
        val settingsStore = FakeSettingsStore(AppSettings(batchSize = 10, sortOrder = SortOrder.NEWEST_FIRST))

        val vm = createViewModel(source, decisionStore, settingsStore)
        vm.loadPhotos()
        advanceUntilIdle()

        assertEquals(listOf(3L, 2L, 1L), (vm.uiState.value.stage as SnapSweepStage.Swiping).batchQueue.map { it.id })

        // Exclude WhatsApp and switch to Oldest First
        vm.toggleFolderIncluded("wa")
        vm.setSortOrder(SortOrder.OLDEST_FIRST)
        advanceUntilIdle()

        assertEquals(listOf(1L, 3L), (vm.uiState.value.stage as SnapSweepStage.Swiping).batchQueue.map { it.id })
    }

    @Test
    fun keptPhotosFromFilteredFolder_doNotReappearWhenSwitchingBackToAllFolders() = runTest(testDispatcher) {
        val photos = mutableListOf(
            makePhoto(id = 1L, dateMillis = 1000L, bucketId = "cam", bucketName = "Camera"),
            makePhoto(id = 2L, dateMillis = 2000L, bucketId = "wa", bucketName = "WhatsApp"),
            makePhoto(id = 3L, dateMillis = 3000L, bucketId = "wa", bucketName = "WhatsApp"),
            makePhoto(id = 4L, dateMillis = 4000L, bucketId = "cam", bucketName = "Camera"),
        )
        val source = FakePhotoSource(photos)
        val decisionStore = FakePhotoDecisionStore()
        val settingsStore = FakeSettingsStore(AppSettings(batchSize = 10, sortOrder = SortOrder.NEWEST_FIRST))

        val vm = createViewModel(source, decisionStore, settingsStore)
        vm.loadPhotos()
        advanceUntilIdle()

        // Filter to WhatsApp only (exclude Camera)
        vm.toggleFolderIncluded("cam")
        advanceUntilIdle()
        assertEquals(listOf(3L, 2L), (vm.uiState.value.stage as SnapSweepStage.Swiping).batchQueue.map { it.id })

        // Keep WhatsApp photo #3, then switch back to All Folders
        vm.swipeKeep()
        advanceUntilIdle()
        vm.selectAllFolders()
        advanceUntilIdle()

        // WhatsApp photo #3 must NOT reappear; only unreviewed photos (4, 2, 1) appear!
        val queueAfterAll = (vm.uiState.value.stage as SnapSweepStage.Swiping).batchQueue.map { it.id }
        assertEquals(listOf(4L, 2L, 1L), queueAfterAll)
    }

    @Test
    fun resetReviewedHistory_restoresKeptPhotosToQueue() = runTest(testDispatcher) {
        val photos = (1L..2L).map { id -> makePhoto(id = id, dateMillis = id * 1000L) }
        val source = FakePhotoSource(photos.toMutableList())
        val decisionStore = FakePhotoDecisionStore()
        val settingsStore = FakeSettingsStore(AppSettings(batchSize = 2))

        val vm = createViewModel(source, decisionStore, settingsStore)
        vm.loadPhotos()
        advanceUntilIdle()

        vm.swipeKeep()
        vm.swipeKeep()
        advanceUntilIdle()
        vm.commitBatchReview()
        advanceUntilIdle()

        assertTrue(vm.uiState.value.stage is SnapSweepStage.AllCaughtUp)

        vm.resetReviewedHistory()
        advanceUntilIdle()

        val swiping = vm.uiState.value.stage as SnapSweepStage.Swiping
        assertEquals(2, swiping.batchQueue.size)
    }

    @Test
    fun mediaFilter_filtersQueueAndFolderCounts() = runTest(testDispatcher) {
        val items = mutableListOf(
            makePhoto(id = 1L, dateMillis = 1000L, bucketId = "cam", bucketName = "Camera"),
            makeVideo(id = 2L, dateMillis = 2000L, bucketId = "cam", bucketName = "Camera", durationMillis = 12_000L),
            makeVideo(id = 3L, dateMillis = 3000L, bucketId = "rec", bucketName = "Screen Recordings", durationMillis = 45_000L),
        )
        val source = FakePhotoSource(items)
        val decisionStore = FakePhotoDecisionStore()
        val settingsStore = FakeSettingsStore(AppSettings(batchSize = 10, mediaFilter = MediaFilter.BOTH))

        val vm = createViewModel(source, decisionStore, settingsStore)
        vm.loadPhotos()
        advanceUntilIdle()

        // Both: all 3 items, 2 folders (Camera: 2, Screen Recordings: 1)
        assertEquals(listOf(3L, 2L, 1L), (vm.uiState.value.stage as SnapSweepStage.Swiping).batchQueue.map { it.id })
        assertEquals(2, vm.uiState.value.folders.size)

        // Videos only: IDs 3 and 2
        vm.setMediaFilter(MediaFilter.VIDEOS_ONLY)
        advanceUntilIdle()
        val videosQueue = (vm.uiState.value.stage as SnapSweepStage.Swiping).batchQueue
        assertEquals(listOf(3L, 2L), videosQueue.map { it.id })
        assertTrue(videosQueue.all { it.isVideo })

        // Photos only: ID 1, only Camera folder visible
        vm.setMediaFilter(MediaFilter.PHOTOS_ONLY)
        advanceUntilIdle()
        val photosQueue = (vm.uiState.value.stage as SnapSweepStage.Swiping).batchQueue
        assertEquals(listOf(1L), photosQueue.map { it.id })
        assertEquals(listOf("cam"), vm.uiState.value.folders.map { it.bucketId })
    }

    @Test
    fun mixedPhotoAndVideoBatch_rescuesVideoAndCommitsBothInSingleTrashRequest() = runTest(testDispatcher) {
        val items = mutableListOf(
            makePhoto(id = 1L, dateMillis = 1000L, sizeBytes = 2_000_000L),
            makeVideo(id = 2L, dateMillis = 2000L, sizeBytes = 15_000_000L, durationMillis = 20_000L),
            makeVideo(id = 3L, dateMillis = 3000L, sizeBytes = 8_000_000L, durationMillis = 10_000L),
        )
        val source = FakePhotoSource(items)
        val decisionStore = FakePhotoDecisionStore()
        val settingsStore = FakeSettingsStore(AppSettings(batchSize = 3, mediaFilter = MediaFilter.BOTH))

        val vm = createViewModel(source, decisionStore, settingsStore)
        val emittedRequests = mutableListOf<PendingTrashRequest>()
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.trashRequests.collect { emittedRequests.add(it) }
        }

        vm.loadPhotos()
        advanceUntilIdle()

        // Trash video 3, trash video 2, trash photo 1
        vm.swipeTrash()
        vm.swipeTrash()
        vm.swipeTrash()
        advanceUntilIdle()

        // Rescue video 2 -> commit should emit 1 request containing video 3 + photo 1
        vm.toggleRescuePhoto(2L)
        vm.commitBatchReview()
        advanceUntilIdle()

        assertEquals(1, emittedRequests.size)
        val trashed = emittedRequests.first().photosToTrash
        assertEquals(listOf(3L, 1L), trashed.map { it.id })
        assertTrue(trashed[0].isVideo)
        assertFalse(trashed[1].isVideo)

        source.photos.removeAll { it.id == 3L || it.id == 1L }
        vm.onTrashRequestResult(confirmed = true)
        advanceUntilIdle()

        assertEquals(2, settingsStore.settings.value.totalTrashedCount)
        assertEquals(10_000_000L, settingsStore.settings.value.totalFreedBytes)
        assertTrue(vm.uiState.value.stage is SnapSweepStage.AllCaughtUp)

        collectJob.cancel()
    }

    @Test
    fun keptVideosFromVideosOnly_doNotReappearWhenSwitchingBackToBoth() = runTest(testDispatcher) {
        val items = mutableListOf(
            makePhoto(id = 1L, dateMillis = 1000L),
            makeVideo(id = 2L, dateMillis = 2000L),
            makeVideo(id = 3L, dateMillis = 3000L),
        )
        val source = FakePhotoSource(items)
        val decisionStore = FakePhotoDecisionStore()
        val settingsStore = FakeSettingsStore(AppSettings(batchSize = 10, mediaFilter = MediaFilter.VIDEOS_ONLY))

        val vm = createViewModel(source, decisionStore, settingsStore)
        vm.loadPhotos()
        advanceUntilIdle()

        // Keep video #3, then switch back to Both
        vm.swipeKeep()
        advanceUntilIdle()
        vm.setMediaFilter(MediaFilter.BOTH)
        advanceUntilIdle()

        val queue = (vm.uiState.value.stage as SnapSweepStage.Swiping).batchQueue.map { it.id }
        assertEquals(listOf(2L, 1L), queue)
    }

    @Test
    fun videoPlaybackSettings_updateSettingsState() = runTest(testDispatcher) {
        val source = FakePhotoSource(mutableListOf())
        val decisionStore = FakePhotoDecisionStore()
        val settingsStore = FakeSettingsStore(AppSettings())

        val vm = createViewModel(source, decisionStore, settingsStore)
        vm.setAutoplayVideos(false)
        vm.setStartVideosMuted(false)
        vm.setLoopVideos(false)
        vm.setDefaultPlaybackSpeed(1.5f)
        advanceUntilIdle()

        val s = vm.uiState.value.settings
        assertFalse(s.autoplayVideos)
        assertFalse(s.startVideosMuted)
        assertFalse(s.loopVideos)
        assertEquals(1.5f, s.defaultPlaybackSpeed, 0.001f)
    }

    @Test
    fun formatDurationAndPlaybackSpeed_handlesEdgeCases() {
        assertEquals("0:00", formatDuration(0L))
        assertEquals("0:08", formatDuration(8_500L))
        assertEquals("1:05", formatDuration(65_000L))
        assertEquals("1:01:01", formatDuration(3_661_000L))
        assertEquals("1x", formatPlaybackSpeed(1.0f))
        assertEquals("1.5x", formatPlaybackSpeed(1.5f))
        assertEquals("2x", formatPlaybackSpeed(2.0f))
    }

    @Test
    fun mediaAccessState_android14ImagesOnlyUpgradeStillNeedsVideoPermission() {
        // Android 14+ grants READ_MEDIA_VISUAL_USER_SELECTED alongside READ_MEDIA_IMAGES.
        val upgradedFromV1 = MediaAccessState(
            hasImagesFull = true,
            hasVideosFull = false,
            hasLimitedVisual = true,
        )
        assertTrue(upgradedFromV1.hasAnyAccess)
        assertFalse(upgradedFromV1.isLimitedOnly)
        assertTrue(upgradedFromV1.needsVideoPermission(MediaFilter.BOTH, sdkInt = 34))
        assertTrue(upgradedFromV1.needsVideoPermission(MediaFilter.VIDEOS_ONLY, sdkInt = 34))
        assertFalse(upgradedFromV1.needsVideoPermission(MediaFilter.PHOTOS_ONLY, sdkInt = 34))

        val fullAccess = upgradedFromV1.copy(hasVideosFull = true)
        assertFalse(fullAccess.needsVideoPermission(MediaFilter.BOTH, sdkInt = 34))
        assertFalse(fullAccess.needsVideoPermission(MediaFilter.VIDEOS_ONLY, sdkInt = 34))
    }

    @Test
    fun skipItem_doesNotPersistDecision_refillsBatch_andUndoRestoresItem() = runTest(testDispatcher) {
        val photos = (1L..4L).map { id -> makePhoto(id = id, dateMillis = id * 1000L) }
        val source = FakePhotoSource(photos.toMutableList())
        val decisionStore = FakePhotoDecisionStore()
        val settingsStore = FakeSettingsStore(AppSettings(batchSize = 2))

        val vm = createViewModel(source, decisionStore, settingsStore)
        vm.loadPhotos()
        advanceUntilIdle()

        // Initial queue: [4, 3], backlog: [2, 1]
        assertEquals(listOf(4L, 3L), (vm.uiState.value.stage as SnapSweepStage.Swiping).batchQueue.map { it.id })

        // Skip photo 4 -> not written to DB, queue refills with 2
        vm.swipeSkip()
        advanceUntilIdle()

        assertTrue(decisionStore.getAllDecisions().isEmpty())
        val afterSkip = vm.uiState.value.stage as SnapSweepStage.Swiping
        assertEquals(listOf(3L, 2L), afterSkip.batchQueue.map { it.id })
        assertEquals(0, afterSkip.batchCompletedCount)
        assertEquals(2, afterSkip.batchTargetSize)
        assertEquals(3, afterSkip.totalRemainingCount)
        assertTrue(afterSkip.canUndo)

        // Undo restores skipped photo 4 back to top of queue
        vm.undoLastSwipe()
        advanceUntilIdle()

        val afterUndo = vm.uiState.value.stage as SnapSweepStage.Swiping
        assertEquals(listOf(4L, 3L), afterUndo.batchQueue.map { it.id })
        assertEquals(4, afterUndo.totalRemainingCount)
        assertFalse(afterUndo.canUndo)
    }

    @Test
    fun skipAllItems_reachesAllCaughtUp_andReviewSkippedRestoresQueue() = runTest(testDispatcher) {
        val photos = (1L..2L).map { id -> makePhoto(id = id, dateMillis = id * 1000L) }
        val source = FakePhotoSource(photos.toMutableList())
        val decisionStore = FakePhotoDecisionStore()
        val settingsStore = FakeSettingsStore(AppSettings(batchSize = 5))

        val vm = createViewModel(source, decisionStore, settingsStore)
        vm.loadPhotos()
        advanceUntilIdle()

        vm.swipeSkip()
        vm.swipeSkip()
        advanceUntilIdle()

        val caughtUp = vm.uiState.value.stage as SnapSweepStage.AllCaughtUp
        assertEquals(2, caughtUp.skippedInSessionCount)
        assertTrue(decisionStore.getAllDecisions().isEmpty())

        vm.reviewSkippedItems()
        advanceUntilIdle()

        val restored = vm.uiState.value.stage as SnapSweepStage.Swiping
        assertEquals(listOf(2L, 1L), restored.batchQueue.map { it.id })
    }

    @Test
    fun skipLastItemAfterDecision_entersBatchReviewAndUndoRestoresSkippedItem() = runTest(testDispatcher) {
        val photos = (1L..2L).map { id -> makePhoto(id = id, dateMillis = id * 1000L) }
        val source = FakePhotoSource(photos.toMutableList())
        val decisionStore = FakePhotoDecisionStore()
        val settingsStore = FakeSettingsStore(AppSettings(batchSize = 5))

        val vm = createViewModel(source, decisionStore, settingsStore)
        vm.loadPhotos()
        advanceUntilIdle()

        vm.swipeKeep()
        vm.swipeSkip()
        advanceUntilIdle()

        val review = vm.uiState.value.stage as SnapSweepStage.BatchReview
        assertEquals(1, review.batchCompletedCount)
        assertTrue(review.stagedItems.isEmpty())

        vm.undoLastSwipe()
        advanceUntilIdle()

        val backToSwiping = vm.uiState.value.stage as SnapSweepStage.Swiping
        assertEquals(listOf(1L), backToSwiping.batchQueue.map { it.id })
        assertEquals(1, backToSwiping.batchCompletedCount)
        assertTrue(backToSwiping.canUndo)
    }

    private fun createViewModel(
        source: FakePhotoSource,
        decisionStore: FakePhotoDecisionStore,
        settingsStore: FakeSettingsStore,
    ): SnapSweepViewModel {
        var fakeTime = 1_000_000L
        return SnapSweepViewModel(
            photoSource = source,
            decisionStore = decisionStore,
            settingsStore = settingsStore,
            clock = { fakeTime++ },
        )
    }

    private fun makePhoto(
        id: Long,
        dateMillis: Long,
        sizeBytes: Long = 1_000_000L,
        bucketId: String = "cam",
        bucketName: String = "Camera",
    ) = PhotoItem(
        id = id,
        contentUriString = "content://media/external/images/media/$id",
        displayName = "IMG_$id.jpg",
        dateTakenMillis = dateMillis,
        sizeBytes = sizeBytes,
        bucketId = bucketId,
        bucketName = bucketName,
        mediaType = MediaType.PHOTO,
    )

    private fun makeVideo(
        id: Long,
        dateMillis: Long,
        sizeBytes: Long = 10_000_000L,
        bucketId: String = "cam",
        bucketName: String = "Camera",
        durationMillis: Long = 15_000L,
    ) = PhotoItem(
        id = id,
        contentUriString = "content://media/external/video/media/$id",
        displayName = "VID_$id.mp4",
        dateTakenMillis = dateMillis,
        sizeBytes = sizeBytes,
        bucketId = bucketId,
        bucketName = bucketName,
        mediaType = MediaType.VIDEO,
        durationMillis = durationMillis,
    )

    private class FakePhotoSource(
        val photos: MutableList<PhotoItem>,
    ) : PhotoSource {
        override suspend fun queryPhotos(
            sortOrder: SortOrder,
            excludedBucketIds: Set<String>,
            mediaFilter: MediaFilter,
        ): List<PhotoItem> {
            val filtered = photos
                .filterNot { it.bucketId in excludedBucketIds }
                .filter { matchesFilter(it, mediaFilter) }
            return when (sortOrder) {
                SortOrder.NEWEST_FIRST -> filtered.sortedWith(
                    compareByDescending<PhotoItem> { it.dateTakenMillis }.thenByDescending { it.id },
                )
                SortOrder.OLDEST_FIRST -> filtered.sortedWith(
                    compareBy<PhotoItem> { it.dateTakenMillis }.thenBy { it.id },
                )
            }
        }

        override suspend fun queryPhotosByIds(ids: Collection<Long>): Map<Long, PhotoItem> {
            val idSet = ids.toSet()
            return photos.filter { it.id in idSet }.associateBy { it.id }
        }

        override suspend fun queryFolders(mediaFilter: MediaFilter): List<FolderInfo> {
            return photos
                .filter { matchesFilter(it, mediaFilter) }
                .groupBy { it.bucketId to it.bucketName }
                .map { (key, list) -> FolderInfo(key.first, key.second, list.size) }
                .sortedByDescending { it.photoCount }
        }

        private fun matchesFilter(item: PhotoItem, filter: MediaFilter): Boolean = when (filter) {
            MediaFilter.BOTH -> true
            MediaFilter.PHOTOS_ONLY -> item.mediaType == MediaType.PHOTO
            MediaFilter.VIDEOS_ONLY -> item.mediaType == MediaType.VIDEO
        }
    }

    private class FakePhotoDecisionStore : PhotoDecisionStore {
        private val map = LinkedHashMap<Long, PhotoDecision>()

        override suspend fun getAllDecisions(): List<PhotoDecision> =
            map.values.sortedByDescending { it.decidedAt }

        override suspend fun getCurrentBatchDecisions(): List<PhotoDecision> =
            map.values.filter { it.inCurrentBatch }.sortedByDescending { it.decidedAt }

        override suspend fun recordDecision(decision: PhotoDecision) {
            map[decision.mediaId] = decision
        }

        override suspend fun deleteDecision(mediaId: Long) {
            map.remove(mediaId)
        }

        override suspend fun deleteDecisions(mediaIds: Collection<Long>) {
            mediaIds.forEach { map.remove(it) }
        }

        override suspend fun finalizeCurrentBatch(
            trashedIds: Collection<Long>,
            rescuedIds: Collection<Long>,
        ) {
            trashedIds.forEach { map.remove(it) }
            rescuedIds.forEach { id ->
                map[id]?.let { existing ->
                    map[id] = existing.copy(status = DecisionStatus.KEPT, inCurrentBatch = false)
                }
            }
            map.keys.toList().forEach { id ->
                val item = map[id] ?: return@forEach
                if (item.inCurrentBatch) {
                    map[id] = item.copy(inCurrentBatch = false)
                }
            }
        }

        override suspend fun clearAll() {
            map.clear()
        }
    }

    private class FakeSettingsStore(initial: AppSettings) : SettingsStore {
        private val _settings = MutableStateFlow(initial)
        override val settings: StateFlow<AppSettings> = _settings.asStateFlow()

        override fun setBatchSize(size: Int) {
            _settings.value = _settings.value.copy(batchSize = size)
        }

        override fun setSortOrder(order: SortOrder) {
            _settings.value = _settings.value.copy(sortOrder = order)
        }

        override fun setExcludedBucketIds(bucketIds: Set<String>) {
            _settings.value = _settings.value.copy(excludedBucketIds = bucketIds)
        }

        override fun toggleBucketExcluded(bucketId: String) {
            val current = _settings.value.excludedBucketIds
            val updated = if (bucketId in current) current - bucketId else current + bucketId
            _settings.value = _settings.value.copy(excludedBucketIds = updated)
        }

        override fun recordTrashedStats(count: Int, freedBytes: Long) {
            _settings.value = _settings.value.copy(
                totalTrashedCount = _settings.value.totalTrashedCount + count,
                totalFreedBytes = _settings.value.totalFreedBytes + freedBytes,
            )
        }

        override fun setMediaFilter(filter: MediaFilter) {
            _settings.value = _settings.value.copy(mediaFilter = filter)
        }

        override fun setAutoplayVideos(enabled: Boolean) {
            _settings.value = _settings.value.copy(autoplayVideos = enabled)
        }

        override fun setStartVideosMuted(muted: Boolean) {
            _settings.value = _settings.value.copy(startVideosMuted = muted)
        }

        override fun setLoopVideos(enabled: Boolean) {
            _settings.value = _settings.value.copy(loopVideos = enabled)
        }

        override fun setDefaultPlaybackSpeed(speed: Float) {
            _settings.value = _settings.value.copy(defaultPlaybackSpeed = speed)
        }
    }
}
