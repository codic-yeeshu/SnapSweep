package com.snapsweep.app.ui.common

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.snapsweep.app.domain.PhotoItem

fun sharePhoto(context: Context, photo: PhotoItem) {
    val label = if (photo.isVideo) "video" else "photo"
    runCatching {
        val uri = Uri.parse(photo.contentUriString)
        val fallbackMime = if (photo.isVideo) "video/*" else "image/*"
        val mimeType = context.contentResolver.getType(uri) ?: fallbackMime
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(
                photo.displayName.ifBlank { label.replaceFirstChar { it.uppercase() } },
                uri,
            )
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(shareIntent, "Share $label").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(chooser)
    }.onFailure {
        Toast.makeText(context, "Unable to share this $label", Toast.LENGTH_SHORT).show()
    }
}
