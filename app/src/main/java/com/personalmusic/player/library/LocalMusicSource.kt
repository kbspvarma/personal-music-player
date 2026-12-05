package com.personalmusic.player.library

import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns

class LocalMusicSource(private val context: Context) {
    fun import(uris: List<Uri>): List<Track> = uris.distinct().mapNotNull { uri ->
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            track(uri)
        }.getOrNull()
    }

    fun track(uri: Uri): Track {
        val fileName = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()
        val retriever = MediaMetadataRetriever()
        val metadata = try {
            runCatching {
                retriever.setDataSource(context, uri)
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE) to
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
            }.getOrNull()
        } finally {
            runCatching { retriever.release() }
        }
        val title = metadata?.first?.takeIf(String::isNotBlank)
            ?: fileName ?: uri.lastPathSegment ?: "Unknown track"
        return Track(uri.toString(), title, uri.toString(), metadata?.second.orEmpty())
    }
}
