package com.snapsweep.app.data

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.provider.MediaStore
import com.snapsweep.app.domain.FolderInfo
import com.snapsweep.app.domain.PhotoItem
import com.snapsweep.app.domain.SortOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MediaStorePhotoSource(context: Context) : PhotoSource {

    private val contentResolver: ContentResolver = context.applicationContext.contentResolver

    private val projection = arrayOf(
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

    private val baseSelection =
        "${MediaStore.Images.Media.IS_TRASHED} = 0 AND ${MediaStore.Images.Media.IS_PENDING} = 0"

    override suspend fun queryPhotos(
        sortOrder: SortOrder,
        excludedBucketIds: Set<String>,
    ): List<PhotoItem> = withContext(Dispatchers.IO) {
        val photos = ArrayList<PhotoItem>()
        contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            projection,
            baseSelection,
            null,
            null,
        )?.use { cursor ->
            val indices = ColumnIndices.from(cursor)
            while (cursor.moveToNext()) {
                val bucketId = cursor.getString(indices.bucketId) ?: DEFAULT_BUCKET_ID
                if (bucketId in excludedBucketIds) continue
                photos.add(readPhoto(cursor, indices, bucketId))
            }
        }

        when (sortOrder) {
            SortOrder.NEWEST_FIRST -> photos.sortWith(
                compareByDescending<PhotoItem> { it.dateTakenMillis }
                    .thenByDescending { it.id },
            )
            SortOrder.OLDEST_FIRST -> photos.sortWith(
                compareBy<PhotoItem> { it.dateTakenMillis }
                    .thenBy { it.id },
            )
        }
        photos
    }

    override suspend fun queryPhotosByIds(ids: Collection<Long>): Map<Long, PhotoItem> =
        withContext(Dispatchers.IO) {
            if (ids.isEmpty()) return@withContext emptyMap()
            val result = LinkedHashMap<Long, PhotoItem>(ids.size)
            ids.distinct().chunked(QUERY_CHUNK_SIZE).forEach { chunk ->
                val placeholders = chunk.joinToString(",") { "?" }
                val selection = "$baseSelection AND ${MediaStore.Images.Media._ID} IN ($placeholders)"
                val selectionArgs = chunk.map { it.toString() }.toTypedArray()
                contentResolver.query(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    selection,
                    selectionArgs,
                    null,
                )?.use { cursor ->
                    val indices = ColumnIndices.from(cursor)
                    while (cursor.moveToNext()) {
                        val bucketId = cursor.getString(indices.bucketId) ?: DEFAULT_BUCKET_ID
                        val item = readPhoto(cursor, indices, bucketId)
                        result[item.id] = item
                    }
                }
            }
            result
        }

    override suspend fun queryFolders(): List<FolderInfo> = withContext(Dispatchers.IO) {
        val folderProjection = arrayOf(
            MediaStore.Images.Media.BUCKET_ID,
            MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
        )
        val counts = LinkedHashMap<String, Pair<String, Int>>()
        contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            folderProjection,
            baseSelection,
            null,
            null,
        )?.use { cursor ->
            val bucketIdIdx = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_ID)
            val bucketNameIdx = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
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
        counts.entries
            .map { (bucketId, nameAndCount) ->
                FolderInfo(
                    bucketId = bucketId,
                    name = nameAndCount.first,
                    photoCount = nameAndCount.second,
                )
            }
            .sortedWith(compareByDescending<FolderInfo> { it.photoCount }.thenBy { it.name.lowercase() })
    }

    fun createTrashIntentSender(photoItems: List<PhotoItem>): IntentSender {
        val uris = photoItems.map { Uri.parse(it.contentUriString) }
        return MediaStore.createTrashRequest(contentResolver, uris, true).intentSender
    }

    private fun readPhoto(
        cursor: android.database.Cursor,
        indices: ColumnIndices,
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
        val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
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
    ) {
        companion object {
            fun from(cursor: android.database.Cursor) = ColumnIndices(
                id = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID),
                displayName = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME),
                dateTaken = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_TAKEN),
                dateModified = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_MODIFIED),
                dateAdded = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED),
                size = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE),
                bucketId = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_ID),
                bucketName = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_DISPLAY_NAME),
                width = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.WIDTH),
                height = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.HEIGHT),
            )
        }
    }

    companion object {
        private const val DEFAULT_BUCKET_ID = "__default__"
        private const val DEFAULT_BUCKET_NAME = "Internal Storage"
        private const val QUERY_CHUNK_SIZE = 400
    }
}
