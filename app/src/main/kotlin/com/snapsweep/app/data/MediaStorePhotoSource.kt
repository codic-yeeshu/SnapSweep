package com.snapsweep.app.data

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.provider.MediaStore
import com.snapsweep.app.domain.FolderInfo
import com.snapsweep.app.domain.MediaFilter
import com.snapsweep.app.domain.MediaType
import com.snapsweep.app.domain.PhotoItem
import com.snapsweep.app.domain.SortOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MediaStorePhotoSource(context: Context) : PhotoSource {

    private val contentResolver: ContentResolver = context.applicationContext.contentResolver

    private val imageProjection = arrayOf(
        MediaStore.Images.Media._ID,
        MediaStore.Images.Media.DISPLAY_NAME,
        MediaStore.Images.Media.DATE_TAKEN,
        MediaStore.Images.Media.DATE_MODIFIED,
        MediaStore.Images.Media.DATE_ADDED,
        MediaStore.Images.Media.SIZE,
        MediaStore.Images.Media.BUCKET_ID,
        MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
        MediaStore.Images.Media.WIDTH,
        MediaStore.Images.Media.HEIGHT,
    )

    private val videoProjection = arrayOf(
        MediaStore.Video.Media._ID,
        MediaStore.Video.Media.DISPLAY_NAME,
        MediaStore.Video.Media.DATE_TAKEN,
        MediaStore.Video.Media.DATE_MODIFIED,
        MediaStore.Video.Media.DATE_ADDED,
        MediaStore.Video.Media.SIZE,
        MediaStore.Video.Media.BUCKET_ID,
        MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
        MediaStore.Video.Media.WIDTH,
        MediaStore.Video.Media.HEIGHT,
        MediaStore.Video.Media.DURATION,
    )

    private val baseSelection =
        "${MediaStore.MediaColumns.IS_TRASHED} = 0 AND ${MediaStore.MediaColumns.IS_PENDING} = 0"

    override suspend fun queryPhotos(
        sortOrder: SortOrder,
        excludedBucketIds: Set<String>,
        mediaFilter: MediaFilter,
    ): List<PhotoItem> = withContext(Dispatchers.IO) {
        val items = ArrayList<PhotoItem>()
        if (mediaFilter != MediaFilter.VIDEOS_ONLY) {
            queryCollection(
                collectionUri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection = imageProjection,
                mediaType = MediaType.PHOTO,
                excludedBucketIds = excludedBucketIds,
                out = items,
            )
        }
        if (mediaFilter != MediaFilter.PHOTOS_ONLY) {
            queryCollection(
                collectionUri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                projection = videoProjection,
                mediaType = MediaType.VIDEO,
                excludedBucketIds = excludedBucketIds,
                out = items,
            )
        }

        when (sortOrder) {
            SortOrder.NEWEST_FIRST -> items.sortWith(
                compareByDescending<PhotoItem> { it.dateTakenMillis }
                    .thenByDescending { it.id },
            )
            SortOrder.OLDEST_FIRST -> items.sortWith(
                compareBy<PhotoItem> { it.dateTakenMillis }
                    .thenBy { it.id },
            )
        }
        items
    }

    override suspend fun queryPhotosByIds(ids: Collection<Long>): Map<Long, PhotoItem> =
        withContext(Dispatchers.IO) {
            if (ids.isEmpty()) return@withContext emptyMap()
            val uniqueIds = ids.distinct()
            val result = LinkedHashMap<Long, PhotoItem>(uniqueIds.size)

            queryCollectionByIds(
                collectionUri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection = imageProjection,
                mediaType = MediaType.PHOTO,
                ids = uniqueIds,
                out = result,
            )

            // MediaStore _IDs are unique across Images and Video; resolve remaining IDs from Video.
            val remainingIds = uniqueIds.filterNot { it in result }
            if (remainingIds.isNotEmpty()) {
                queryCollectionByIds(
                    collectionUri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    projection = videoProjection,
                    mediaType = MediaType.VIDEO,
                    ids = remainingIds,
                    out = result,
                )
            }
            result
        }

    override suspend fun queryFolders(mediaFilter: MediaFilter): List<FolderInfo> =
        withContext(Dispatchers.IO) {
            val counts = LinkedHashMap<String, Pair<String, Int>>()
            if (mediaFilter != MediaFilter.VIDEOS_ONLY) {
                accumulateFolders(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, counts)
            }
            if (mediaFilter != MediaFilter.PHOTOS_ONLY) {
                accumulateFolders(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, counts)
            }
            counts.entries
                .map { (bucketId, nameAndCount) ->
                    FolderInfo(
                        bucketId = bucketId,
                        name = nameAndCount.first,
                        photoCount = nameAndCount.second,
                    )
                }
                .sortedWith(
                    compareByDescending<FolderInfo> { it.photoCount }
                        .thenBy { it.name.lowercase() },
                )
        }

    fun createTrashIntentSender(photoItems: List<PhotoItem>): IntentSender {
        val uris = photoItems.map { Uri.parse(it.contentUriString) }
        return MediaStore.createTrashRequest(contentResolver, uris, true).intentSender
    }

    private fun queryCollection(
        collectionUri: Uri,
        projection: Array<String>,
        mediaType: MediaType,
        excludedBucketIds: Set<String>,
        out: MutableList<PhotoItem>,
    ) {
        runCatching {
            contentResolver.query(
                collectionUri,
                projection,
                baseSelection,
                null,
                null,
            )?.use { cursor ->
                val indices = ColumnIndices.from(cursor, hasDuration = mediaType == MediaType.VIDEO)
                while (cursor.moveToNext()) {
                    val bucketId = cursor.getString(indices.bucketId) ?: DEFAULT_BUCKET_ID
                    if (bucketId in excludedBucketIds) continue
                    out.add(readMediaItem(cursor, indices, collectionUri, mediaType, bucketId))
                }
            }
        }
    }

    private fun queryCollectionByIds(
        collectionUri: Uri,
        projection: Array<String>,
        mediaType: MediaType,
        ids: List<Long>,
        out: MutableMap<Long, PhotoItem>,
    ) {
        ids.chunked(QUERY_CHUNK_SIZE).forEach { chunk ->
            val placeholders = chunk.joinToString(",") { "?" }
            val selection = "$baseSelection AND ${MediaStore.MediaColumns._ID} IN ($placeholders)"
            val selectionArgs = chunk.map { it.toString() }.toTypedArray()
            runCatching {
                contentResolver.query(
                    collectionUri,
                    projection,
                    selection,
                    selectionArgs,
                    null,
                )?.use { cursor ->
                    val indices = ColumnIndices.from(cursor, hasDuration = mediaType == MediaType.VIDEO)
                    while (cursor.moveToNext()) {
                        val bucketId = cursor.getString(indices.bucketId) ?: DEFAULT_BUCKET_ID
                        val item = readMediaItem(cursor, indices, collectionUri, mediaType, bucketId)
                        out[item.id] = item
                    }
                }
            }
        }
    }

    private fun accumulateFolders(
        collectionUri: Uri,
        counts: MutableMap<String, Pair<String, Int>>,
    ) {
        val folderProjection = arrayOf(
            MediaStore.MediaColumns.BUCKET_ID,
            MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
        )
        runCatching {
            contentResolver.query(
                collectionUri,
                folderProjection,
                baseSelection,
                null,
                null,
            )?.use { cursor ->
                val bucketIdIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.BUCKET_ID)
                val bucketNameIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
                while (cursor.moveToNext()) {
                    val bucketId = cursor.getString(bucketIdIdx) ?: DEFAULT_BUCKET_ID
                    val name = cursor.getString(bucketNameIdx)?.takeIf { it.isNotBlank() } ?: DEFAULT_BUCKET_NAME
                    val existing = counts[bucketId]
                    counts[bucketId] = if (existing == null) {
                        name to 1
                    } else {
                        existing.first to (existing.second + 1)
                    }
                }
            }
        }
    }

    private fun readMediaItem(
        cursor: android.database.Cursor,
        indices: ColumnIndices,
        collectionUri: Uri,
        mediaType: MediaType,
        bucketId: String,
    ): PhotoItem {
        val id = cursor.getLong(indices.id)
        val displayName = cursor.getString(indices.displayName).orEmpty()
        val dateTaken = cursor.getLong(indices.dateTaken)
        val dateModifiedSeconds = cursor.getLong(indices.dateModified)
        val dateAddedSeconds = cursor.getLong(indices.dateAdded)
        val effectiveDateMillis = when {
            dateTaken > 0L -> dateTaken
            dateModifiedSeconds > 0L -> dateModifiedSeconds * 1000L
            dateAddedSeconds > 0L -> dateAddedSeconds * 1000L
            else -> 0L
        }
        val sizeBytes = cursor.getLong(indices.size).coerceAtLeast(0L)
        val bucketName = cursor.getString(indices.bucketName)?.takeIf { it.isNotBlank() } ?: DEFAULT_BUCKET_NAME
        val width = cursor.getInt(indices.width)
        val height = cursor.getInt(indices.height)
        val durationMillis = if (indices.duration >= 0) {
            cursor.getLong(indices.duration).coerceAtLeast(0L)
        } else {
            0L
        }
        val uri = ContentUris.withAppendedId(collectionUri, id)
        return PhotoItem(
            id = id,
            contentUriString = uri.toString(),
            displayName = displayName,
            dateTakenMillis = effectiveDateMillis,
            sizeBytes = sizeBytes,
            bucketId = bucketId,
            bucketName = bucketName,
            width = width,
            height = height,
            mediaType = mediaType,
            durationMillis = durationMillis,
        )
    }

    private class ColumnIndices(
        val id: Int,
        val displayName: Int,
        val dateTaken: Int,
        val dateModified: Int,
        val dateAdded: Int,
        val size: Int,
        val bucketId: Int,
        val bucketName: Int,
        val width: Int,
        val height: Int,
        val duration: Int,
    ) {
        companion object {
            fun from(cursor: android.database.Cursor, hasDuration: Boolean) = ColumnIndices(
                id = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID),
                displayName = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME),
                dateTaken = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_TAKEN),
                dateModified = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED),
                dateAdded = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED),
                size = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE),
                bucketId = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.BUCKET_ID),
                bucketName = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME),
                width = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.WIDTH),
                height = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.HEIGHT),
                duration = if (hasDuration) cursor.getColumnIndex(MediaStore.Video.Media.DURATION) else -1,
            )
        }
    }

    companion object {
        private const val DEFAULT_BUCKET_ID = "__default__"
        private const val DEFAULT_BUCKET_NAME = "Internal Storage"
        private const val QUERY_CHUNK_SIZE = 400
    }
}
