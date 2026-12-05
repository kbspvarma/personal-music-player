package com.personalmusic.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import androidx.lifecycle.Lifecycle
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.personalmusic.player.drive.driveTrackUri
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
                .putString("playlists", JSONObject()
                    .put("Road trip", JSONArray(listOf(second, first)))
                    .put("road trip", JSONArray(listOf(first))).toString())
                .apply()
            val repo = LibraryRepository(db, LocalMusicSource(context), prefs)
            repo.migrateLocalLibrary()
            repo.migrateLocalLibrary()
            val dao = repo.dao
            val playlists = dao.playlists().first()
            assertEquals(setOf("Road trip", "road trip"), playlists.map { it.name }.toSet())
            val playlist = playlists.single { it.name == "Road trip" }
            assertEquals(listOf(second, first),
                dao.playlistTracks().first().filter { it.playlistId == playlist.id }.map { it.trackId })
            assertEquals(listOf(second), dao.favourites().first())
            assertEquals(2, dao.tracks().first().size)
            dao.addPlaylistTrack(playlist.id, second)
            assertEquals(2, dao.playlistTracks().first().count { it.playlistId == playlist.id })
            dao.deletePlaylist(playlists.single { it.name == "road trip" }.id)
            val other = dao.createPlaylist(Playlist(name = "Other"))
            dao.addPlaylistTrack(other, first)
            dao.deletePlaylist(playlist.id)
            assertEquals(other, dao.playlistTracks().first().single().playlistId)
        } finally {
            db.close()
        }
    }

    @Test
    fun advancesTracksWithAnotherAppOpenAndTheScreenOff() = runBlocking {
        val firstFile = createWave("background-first.wav", seconds = 12)
        val nextFile = createWave("background-next.wav", seconds = 30)
        val first = Track("background-first", "First track", Uri.fromFile(firstFile).toString())
        val next = Track("background-next", "Next track", Uri.fromFile(nextFile).toString())
        val dao = context.graph.library.dao
        dao.clearHistory()
        dao.saveTracks(listOf(first, next))
        try {
            ActivityScenario.launch(MainActivity::class.java).use { activity ->
                withController { controller ->
                    controller.setMediaItems(listOf(first.mediaItem(), next.mediaItem()), 0, C.TIME_UNSET)
                    controller.prepare()
                    controller.play()
                    awaitPlaying(controller)
                }
                shell("am start -a android.settings.SETTINGS")
                withTimeout(10_000) {
                    while (activity.state.isAtLeast(Lifecycle.State.STARTED)) delay(100)
                }
                awaitForegroundPlayback()

                val power = requireNotNull(context.getSystemService(PowerManager::class.java))
                shell("input keyevent KEYCODE_SLEEP")
                try {
                    withTimeout(5_000) {
                        while (power.isInteractive) delay(50)
                    }
                    // The session must advance before a controller reconnects.
                    withTimeout(25_000) { dao.history().first { entries -> entries.any { it.trackId == next.id } } }
                    awaitForegroundPlayback()

                    withController { controller ->
                        assertEquals(next.id, controller.currentMediaItem?.mediaId)
                        assertTrue("The second track must be playing with the screen off.", controller.isPlaying)
                        withContext(Dispatchers.IO) { shell("cmd media_session dispatch pause") }
                        withTimeout(5_000) {
                            while (controller.playWhenReady) delay(100)
                        }
                        awaitForegroundPlayback()
                        withContext(Dispatchers.IO) { shell("cmd media_session dispatch play") }
                        awaitPlaying(controller)
                        controller.pause()
                        controller.clearMediaItems()
                    }
                } finally {
                    shell("input keyevent KEYCODE_WAKEUP")
                    shell("wm dismiss-keyguard")
                    shell("input keyevent KEYCODE_HOME")
                }
            }
        } finally {
            firstFile.delete()
            nextFile.delete()
        }
    }

    @Test
    fun playsSavedDriveAudioWithoutAGoogleAccount() = runBlocking {
        val account = "offline-test@example.invalid"
        val id = driveTrackUri(account, "offline-test-file").toString()
        val saved = context.graph.downloads.file(id)
        saved.parentFile?.mkdirs()
        val source = createWave("offline.wav")
        source.copyTo(saved, overwrite = true)
        try {
            assertEquals(null, context.graph.settings.values.value.account)
            verifyPlayback(Track(id, "Saved Drive test", id, driveAccount = account,
                driveFileId = "offline-test-file"))
        } finally {
            source.delete()
            saved.delete()
        }
    }

    private suspend fun verifyPlayback(track: Track) {
        val dao = context.graph.library.dao
        dao.clearHistory()
        dao.saveTracks(listOf(track))
        ActivityScenario.launch(MainActivity::class.java).use {
            withController { controller ->
                controller.setMediaItem(track.mediaItem())
                controller.prepare()
                controller.play()
                awaitPlaying(controller)
                assertEquals(track.id, controller.currentMediaItem?.mediaId)
                controller.repeatMode = Player.REPEAT_MODE_ONE
                controller.shuffleModeEnabled = true
                controller.pause()
                controller.clearMediaItems()
            }
            val history = withTimeout(10_000) { dao.history().first { it.isNotEmpty() } }
            assertEquals(track.id, history.first().trackId)
        }
    }

    private suspend fun withController(block: suspend (MediaController) -> Unit) {
        val future: ListenableFuture<MediaController> = withContext(Dispatchers.Main) {
            val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
            MediaController.Builder(context, token).buildAsync()
        }
        try {
            val controller = withContext(Dispatchers.IO) { future.get(10, TimeUnit.SECONDS) }
            withContext(Dispatchers.Main) { block(controller) }
        } finally {
            withContext(Dispatchers.Main) { MediaController.releaseFuture(future) }
        }
    }

    private suspend fun awaitPlaying(controller: MediaController) {
        withTimeout(15_000) {
            while (!controller.isPlaying && controller.playerError == null) delay(50)
        }
        assertTrue(controller.playerError?.toString(), controller.isPlaying)
    }

    private suspend fun awaitForegroundPlayback() {
        withContext(Dispatchers.IO) {
            withTimeout(5_000) {
                val service = "${context.packageName}/.playback.PlaybackService"
                while (!shell("dumpsys activity services $service").contains("isForeground=true")) delay(100)
            }
        }
    }

    private fun shell(command: String): String {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        return ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command)).use {
            it.readBytes().decodeToString()
        }
    }

    private fun createWave(name: String, seconds: Int = 6): File {
        val sampleRate = 8_000
        val size = sampleRate * 2 * seconds
        val data = ByteBuffer.allocate(44 + size).order(ByteOrder.LITTLE_ENDIAN)
        data.put("RIFF".toByteArray()).putInt(36 + size).put("WAVEfmt ".toByteArray())
        data.putInt(16).putShort(1).putShort(1).putInt(sampleRate).putInt(sampleRate * 2)
        data.putShort(2).putShort(16).put("data".toByteArray()).putInt(size)
        return File(context.cacheDir, name).apply { writeBytes(data.array()) }
    }
}
