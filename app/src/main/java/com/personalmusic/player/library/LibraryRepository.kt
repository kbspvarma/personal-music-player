package com.personalmusic.player.library

import android.content.SharedPreferences
import android.net.Uri
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException

data class LocalImportItem(val alreadyAdded: Boolean = false, val failure: String? = null)

class LibraryRepository(
    private val db: LibraryDatabase,
    private val local: LocalMusicSource,
    private val legacy: SharedPreferences,
) {
    val dao = db.library()

    suspend fun import(uri: Uri): LocalImportItem = withContext(Dispatchers.IO) {
        val track = try {
            local.import(uri)
        } catch (_: SecurityException) {
            return@withContext LocalImportItem(failure = "${local.fileName(uri)} · File access was denied.")
        } catch (_: IOException) {
            return@withContext LocalImportItem(failure = "${local.fileName(uri)} · Could not open the file.")
        }
        val alreadyAdded = dao.track(track.id) != null
        dao.saveTracks(listOf(track))
        LocalImportItem(alreadyAdded)
    }

    suspend fun audioDetails(uri: Uri): AudioDetails = withContext(Dispatchers.IO) {
        local.details(uri, includeArtwork = true)
    }

    suspend fun replaceDriveLibrary(account: String, tracks: List<Track>) {
        db.withTransaction {
            dao.hideDriveTracks(account)
            dao.saveTracks(tracks)
        }
    }

    suspend fun played(id: String) {
        db.withTransaction {
            if (dao.track(id) != null) {
                dao.recordHistory(HistoryEntry(id, System.currentTimeMillis()))
                dao.trimHistory()
            }
        }
    }

    suspend fun migrateLocalLibrary() = withContext(Dispatchers.IO) {
        val migration = "preferences-library-v1"
        if (dao.migrated(migration)) return@withContext
        val playlists = runCatching { JSONObject(legacy.getString("playlists", "{}").orEmpty()) }
            .getOrElse { JSONObject() }
        val tracks = legacy.getStringSet("uris", emptySet()).orEmpty().map { local.track(Uri.parse(it)) }
        db.withTransaction {
            if (dao.migrated(migration)) return@withTransaction
            dao.saveTracks(tracks)
            legacy.getStringSet("favourites", emptySet()).orEmpty().forEach {
                dao.addFavourite(Favourite(it))
            }
            playlists.keys().forEach { name ->
                val id = dao.createPlaylist(Playlist(name = name))
                val entries = playlists.optJSONArray(name) ?: return@forEach
                for (index in 0 until entries.length()) {
                    val trackId = entries.optString(index)
                    if (trackId.isNotBlank()) dao.addPlaylistTrack(id, trackId)
                }
            }
            dao.finishMigration(CompletedMigration(migration))
        }
    }
}
