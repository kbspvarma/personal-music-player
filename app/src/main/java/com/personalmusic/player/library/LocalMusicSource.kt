package com.personalmusic.player.library

import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import java.io.FileNotFoundException

data class AudioDetails(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val durationMs: Long? = null,
    val fileName: String? = null,
    val sizeBytes: Long? = null,
    val artwork: ByteArray? = null,
)

class LocalMusicSource(private val context: Context) {
    fun import(uri: Uri): Track {
        val resolver = context.contentResolver
        resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        (resolver.openFileDescriptor(uri, "r") ?: throw FileNotFoundException()).close()
        return track(uri)
    }

    fun fileName(uri: Uri): String = fileDetails(uri).fileName ?: uri.lastPathSegment ?: "Selected file"

    fun track(uri: Uri): Track {
        val details = details(uri)
        val id = uri.toString()
        return Track(id, details.title ?: details.fileName ?: uri.lastPathSegment ?: "Unknown track",
            id, details.artist.orEmpty(), size = details.sizeBytes)
    }

    fun details(uri: Uri, includeArtwork: Boolean = false): AudioDetails {
        val file = fileDetails(uri)
        val retriever = MediaMetadataRetriever()
        return try {
            runCatching {
                retriever.setDataSource(context, uri)
                file.copy(
                    title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf(String::isNotBlank),
                    artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.takeIf(String::isNotBlank),
                    album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.takeIf(String::isNotBlank),
                    durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull(),
                    artwork = if (includeArtwork) retriever.embeddedPicture else null,
                )
            }.getOrDefault(file)
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun fileDetails(uri: Uri): AudioDetails = runCatching {
        context.contentResolver.query(
            uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null,
        )?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val name = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val size = cursor.getColumnIndex(OpenableColumns.SIZE)
            AudioDetails(
                fileName = if (name >= 0) cursor.getString(name) else null,
                sizeBytes = if (size >= 0 && !cursor.isNull(size)) cursor.getLong(size) else null,
            )
        }
    }.getOrNull() ?: AudioDetails()
}
