package com.personalmusic.player.playback

import android.app.PendingIntent
import android.content.Intent
import android.database.sqlite.SQLiteException
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.personalmusic.player.MainActivity
import com.personalmusic.player.graph
import com.personalmusic.player.library.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

fun Track.mediaItem(): MediaItem = MediaItem.Builder()
    .setMediaId(id)
    .setUri(uri)
    .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist(artist).build())
    .build()

@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val network = OkHttpDataSource.Factory(graph.http)
        val upstream = DefaultDataSource.Factory(this, network)
        val dataSource = DataSource.Factory { PlaybackDataSource(upstream.createDataSource(), graph) }
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSource))
            .build()
        player.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
        player.setHandleAudioBecomingNoisy(true)
        player.setWakeMode(C.WAKE_MODE_NETWORK)
        player.addListener(object : Player.Listener {
            private var played: String? = null

            override fun onEvents(player: Player, events: Player.Events) {
                if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) played = null
                val id = player.currentMediaItem?.mediaId ?: return
                if (player.isPlaying && played != id) {
                    played = id
                    scope.launch {
                        try {
                            graph.library.played(id)
                        } catch (failure: SQLiteException) {
                            Log.w("TuneSphere", "Could not save listening history.", failure)
                        }
                    }
                }
            }
        })
        val activityIntent = PendingIntent.getActivity(this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        session = MediaSession.Builder(this, player)
            .setSessionActivity(activityIntent)
            .setCallback(LibrarySessionCallback())
            .build()
    }

    private inner class LibrarySessionCallback : MediaSession.Callback {
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> {
            if (controller.packageName != packageName) {
                return Futures.immediateFailedFuture(SecurityException("Only TuneSphere can add tracks."))
            }
            val result = SettableFuture.create<MutableList<MediaItem>>()
            val job = scope.launch {
                try {
                    val tracks = mediaItems.map(MediaItem::mediaId).distinct().chunked(500)
                        .flatMap { ids -> graph.library.dao.tracksById(ids) }
                        .associateBy(Track::id)
                    val resolved = mediaItems.map { item ->
                        requireNotNull(tracks[item.mediaId]) { "Track unavailable." }.mediaItem()
                    }
                    result.set(resolved.toMutableList())
                } catch (failure: Exception) {
                    result.setException(failure)
                }
            }
            job.invokeOnCompletion { if (it != null) result.cancel(false) }
            return result
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        scope.cancel()
        session?.let {
            val player = it.player
            it.release()
            player.release()
        }
        session = null
        super.onDestroy()
    }
}
