package com.personalmusic.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.personalmusic.player.library.LibraryDatabase
import com.personalmusic.player.library.LibraryRepository
import com.personalmusic.player.library.LocalMusicSource
import com.personalmusic.player.library.Playlist
import com.personalmusic.player.library.Track
import com.personalmusic.player.playback.PlaybackService
import com.personalmusic.player.playback.mediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class LibraryDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun migratesSharedPreferencesAndPreservesPlaylistOrder() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).build()
        try {
            val prefs = context.getSharedPreferences("migration-test", Context.MODE_PRIVATE)
            val first = Uri.fromFile(createWave("first.wav")).toString()
            val second = Uri.fromFile(createWave("second.wav")).toString()
            prefs.edit().clear().putStringSet("uris", setOf(first, second))
                .putStringSet("favourites", setOf(second))
                .putString("playlists", JSONObject().put("Road trip", JSONArray(listOf(second, first))).toString())
                .apply()
            val repo = LibraryRepository(db, LocalMusicSource(context), prefs)
            repo.migrateLocalLibrary()
            repo.migrateLocalLibrary()
            val dao = repo.dao
            val playlist = dao.playlists().first().single()
            assertEquals("Road trip", playlist.name)
            assertEquals(listOf(second, first), dao.playlistTracks().first().map { it.trackId })
            assertEquals(listOf(second), dao.favourites().first())
            assertEquals(2, dao.tracks().first().size)
            dao.addPlaylistTrack(playlist.id, second)
            assertEquals(2, dao.playlistTracks().first().size)
            val other = dao.createPlaylist(Playlist(name = "Other"))
            dao.addPlaylistTrack(other, first)
            dao.deletePlaylist(playlist.id)
            assertEquals(other, dao.playlistTracks().first().single().playlistId)
        } finally {
            db.close()
        }
    }

    @Test
    fun playsLocalAudioThroughMediaSessionAndRecordsHistory() = runBlocking {
        val file = createWave("playback.wav")
        val track = Track("device-test-track", "Playback test", Uri.fromFile(file).toString())
        val dao = context.graph.library.dao
        dao.clearHistory()
        dao.saveTracks(listOf(track))
        val future = withContext(Dispatchers.Main) {
            val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
            MediaController.Builder(context, token).buildAsync()
        }
        try {
            val controller = future.get(10, TimeUnit.SECONDS)
            withContext(Dispatchers.Main) {
                controller.setMediaItem(track.mediaItem())
                controller.prepare()
                controller.play()
                withTimeout(15_000) {
                    while (!controller.isPlaying && controller.playerError == null) delay(50)
                }
                assertTrue(controller.playerError?.toString(), controller.isPlaying)
                assertEquals(track.id, controller.currentMediaItem?.mediaId)
                controller.repeatMode = Player.REPEAT_MODE_ONE
                controller.shuffleModeEnabled = true
                controller.pause()
            }
            val history = withTimeout(10_000) { dao.history().first { it.isNotEmpty() } }
            assertEquals(track.id, history.first().trackId)
        } finally {
            withContext(Dispatchers.Main) { MediaController.releaseFuture(future) }
            file.delete()
        }
    }

    private fun createWave(name: String): File {
        val sampleRate = 8_000
        val size = sampleRate * 2 * 6
        val data = ByteBuffer.allocate(44 + size).order(ByteOrder.LITTLE_ENDIAN)
        data.put("RIFF".toByteArray()).putInt(36 + size).put("WAVEfmt ".toByteArray())
        data.putInt(16).putShort(1).putShort(1).putInt(sampleRate).putInt(sampleRate * 2)
        data.putShort(2).putShort(16).put("data".toByteArray()).putInt(size)
        return File(context.cacheDir, name).apply { writeBytes(data.array()) }
    }
}
