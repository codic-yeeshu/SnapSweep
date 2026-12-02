package com.snapsweep.app.ui.common

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.snapsweep.app.domain.PhotoItem

fun sharePhoto(context: Context, photo: PhotoItem) {
    runCatching {
        val uri = Uri.parse(photo.contentUriString)
        val mimeType = context.contentResolver.getType(uri) ?: "image/*"
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(photo.displayName.ifBlank { "Photo" }, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(shareIntent, "Share photo").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(chooser)
    }.onFailure {
        Toast.makeText(context, "Unable to share this photo", Toast.LENGTH_SHORT).show()
    }
}
