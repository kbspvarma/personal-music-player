package com.personalmusic.player.library

import android.content.SharedPreferences
import android.net.Uri
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

class LibraryRepository(
    private val db: LibraryDatabase,
    private val local: LocalMusicSource,
    private val legacy: SharedPreferences,
) {
    val dao = db.library()

    suspend fun import(uris: List<Uri>): Int = withContext(Dispatchers.IO) {
        val tracks = local.import(uris)
        dao.saveTracks(tracks)
        tracks.size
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
            val playlistIds = mutableMapOf<String, Long>()
            playlists.keys().forEach { name ->
                val id = playlistIds.getOrPut(name.lowercase()) { dao.createPlaylist(Playlist(name = name)) }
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
