package com.personalmusic.player.library

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "tracks")
data class Track(
    @PrimaryKey val id: String,
    val title: String,
    val uri: String,
    val artist: String = "",
    val driveAccount: String? = null,
    val driveFileId: String? = null,
    val size: Long? = null,
    val inLibrary: Boolean = true,
)

@Entity(tableName = "favourites")
data class Favourite(@PrimaryKey val trackId: String)

@Entity(tableName = "playlists", indices = [Index(value = ["name"], unique = true)])
data class Playlist(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
)

@Entity(
    tableName = "playlist_tracks",
    primaryKeys = ["playlistId", "trackId"],
    foreignKeys = [ForeignKey(
        entity = Playlist::class,
        parentColumns = ["id"],
        childColumns = ["playlistId"],
        onDelete = ForeignKey.CASCADE,
    )],
)
data class PlaylistTrack(val playlistId: Long, val trackId: String, val position: Long)

@Entity(tableName = "history")
data class HistoryEntry(@PrimaryKey val trackId: String, val playedAt: Long)

@Dao
interface LibraryDao {
    @Query("SELECT * FROM tracks ORDER BY title COLLATE NOCASE, id")
    fun tracks(): Flow<List<Track>>

    @Query("SELECT * FROM tracks WHERE id = :id")
    suspend fun track(id: String): Track?

    @Query("SELECT * FROM tracks WHERE id IN (:ids)")
    suspend fun tracksById(ids: List<String>): List<Track>

    @Upsert
    suspend fun saveTracks(tracks: List<Track>)

    @Query("UPDATE tracks SET inLibrary = 0 WHERE driveAccount = :account")
    suspend fun hideDriveTracks(account: String)

    @Query("SELECT trackId FROM favourites")
    fun favourites(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addFavourite(favourite: Favourite)

    @Query("DELETE FROM favourites WHERE trackId = :id")
    suspend fun removeFavourite(id: String)

    @Query("SELECT * FROM playlists ORDER BY name COLLATE NOCASE")
    fun playlists(): Flow<List<Playlist>>

    @Insert
    suspend fun createPlaylist(playlist: Playlist): Long

    @Query("UPDATE playlists SET name = :name WHERE id = :id")
    suspend fun renamePlaylist(id: Long, name: String)

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun deletePlaylist(id: Long)

    @Query("SELECT * FROM playlist_tracks ORDER BY position, trackId")
    fun playlistTracks(): Flow<List<PlaylistTrack>>

    @Query("""
        INSERT OR IGNORE INTO playlist_tracks (playlistId, trackId, position)
        SELECT :playlistId, :trackId, COALESCE(MAX(position), -1) + 1
        FROM playlist_tracks WHERE playlistId = :playlistId
    """)
    suspend fun addPlaylistTrack(playlistId: Long, trackId: String)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun removePlaylistTrack(playlistId: Long, trackId: String)

    @Query("SELECT * FROM history ORDER BY playedAt DESC LIMIT 200")
    fun history(): Flow<List<HistoryEntry>>

    @Upsert
    suspend fun recordHistory(entry: HistoryEntry)

    @Query("DELETE FROM history WHERE trackId NOT IN (SELECT trackId FROM history ORDER BY playedAt DESC LIMIT 200)")
    suspend fun trimHistory()

    @Query("DELETE FROM history")
    suspend fun clearHistory()

    @Query("SELECT EXISTS(SELECT 1 FROM migrations WHERE name = :name)")
    suspend fun migrated(name: String): Boolean

    @Insert
    suspend fun finishMigration(migration: CompletedMigration)
}

@Entity(tableName = "migrations")
data class CompletedMigration(@PrimaryKey val name: String)

@Database(
    entities = [Track::class, Favourite::class, Playlist::class, PlaylistTrack::class,
        HistoryEntry::class, CompletedMigration::class],
    version = 1,
)
abstract class LibraryDatabase : RoomDatabase() {
    abstract fun library(): LibraryDao
}
