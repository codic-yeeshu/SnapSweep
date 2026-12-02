package com.snapsweep.app.ui.common

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Size
import coil.ImageLoader
import coil.decode.DataSource
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.request.Options
import coil.size.pxOrElse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Loads OS-cached thumbnails for MediaStore video URIs without requiring extra dependencies.
 */
class VideoThumbnailFetcher(
    private val uri: Uri,
    private val options: Options,
) : Fetcher {

    override suspend fun fetch(): FetchResult? = withContext(Dispatchers.IO) {
        val targetWidth = options.size.width.pxOrElse { DEFAULT_SIZE_PX }.coerceIn(128, MAX_SIZE_PX)
        val targetHeight = options.size.height.pxOrElse { DEFAULT_SIZE_PX }.coerceIn(128, MAX_SIZE_PX)
        val context = options.context

        val bitmap: Bitmap? = runCatching {
            context.contentResolver.loadThumbnail(uri, Size(targetWidth, targetHeight), null)
        }.getOrNull() ?: extractFallbackFrame(context, uri)

        bitmap?.let {
            DrawableResult(
                drawable = BitmapDrawable(context.resources, it),
                isSampled = true,
                dataSource = DataSource.DISK,
            )
        }
    }

    private fun extractFallbackFrame(context: android.content.Context, uri: Uri): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    class Factory : Fetcher.Factory<Uri> {
        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
            if (data.scheme != ContentResolver.SCHEME_CONTENT) return null
            val path = data.path.orEmpty()
            val isVideoUri = path.contains("/video/") ||
                options.context.contentResolver.getType(data)?.startsWith("video/") == true
            return if (isVideoUri) VideoThumbnailFetcher(data, options) else null
        }
    }

    companion object {
        private const val DEFAULT_SIZE_PX = 720
        private const val MAX_SIZE_PX = 1080
    }
}
