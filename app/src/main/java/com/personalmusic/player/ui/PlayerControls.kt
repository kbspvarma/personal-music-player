package com.personalmusic.player.ui

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import com.personalmusic.player.drive.DriveConsentRequired
import kotlinx.coroutines.delay

data class QueueSong(val id: String, val title: String, val artist: String)

data class PlaybackState(
    val hasMedia: Boolean = false,
    val mediaId: String? = null,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val artwork: ByteArray? = null,
    val position: Long = 0L,
    val duration: Long = 0L,
    val playing: Boolean = false,
    val loading: Boolean = false,
    val seekable: Boolean = false,
    val previous: Boolean = false,
    val next: Boolean = false,
    val shuffle: Boolean = false,
    val repeat: Int = Player.REPEAT_MODE_OFF,
    val queue: List<QueueSong> = emptyList(),
    val activeIndex: Int = -1,
    val error: String? = null,
)

@Composable
fun rememberPlayback(controller: MediaController?): PlaybackState {
    var state by remember(controller) { mutableStateOf(controller?.snapshot() ?: PlaybackState()) }
    DisposableEffect(controller) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                state = player.snapshot()
            }
        }
        controller?.addListener(listener)
        onDispose { controller?.removeListener(listener) }
    }
    LaunchedEffect(controller, state.playing) {
        if (controller != null && state.playing) {
            while (true) {
                state = state.copy(position = controller.currentPosition.coerceAtLeast(0))
                delay(350)
            }
        }
    }
    return state
}

private fun Player.snapshot() = PlaybackState(
    hasMedia = mediaItemCount > 0,
    mediaId = currentMediaItem?.mediaId,
    title = mediaMetadata.title?.toString().orEmpty(),
    artist = mediaMetadata.artist?.toString().orEmpty(),
    album = mediaMetadata.albumTitle?.toString().orEmpty(),
    artwork = mediaMetadata.artworkData,
    position = currentPosition.coerceAtLeast(0L),
    duration = duration.coerceAtLeast(0L),
    playing = playWhenReady && playbackState != Player.STATE_ENDED && playerError == null,
    loading = playbackState == Player.STATE_BUFFERING,
    seekable = isCurrentMediaItemSeekable,
    previous = isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM),
    next = isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM),
    shuffle = shuffleModeEnabled,
    repeat = repeatMode,
    queue = List(mediaItemCount) { index ->
        val item = getMediaItemAt(index)
        QueueSong(item.mediaId, item.mediaMetadata.title?.toString() ?: "Track ${index + 1}",
            item.mediaMetadata.artist?.toString().orEmpty())
    },
    activeIndex = currentMediaItemIndex,
    error = playerError?.userMessage(),
)

private fun PlaybackException.userMessage(): String = when {
    generateSequence<Throwable>(this) { it.cause }.any { it is DriveConsentRequired } ->
        "Authorize the track’s Google account in Settings, then retry."
    errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
        errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
        "Check your connection, then retry playback."
    errorCode == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ||
        errorCode == PlaybackException.ERROR_CODE_IO_NO_PERMISSION ->
        "This file is unavailable. Check the source or import the file again."
    else -> "Could not play this track ($errorCodeName)."
}

@Composable
fun PlayerBar(
    state: PlaybackState,
    controller: MediaController?,
    artwork: ImageBitmap?,
    showNowPlaying: () -> Unit,
    showQueue: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, tonalElevation = 4.dp) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f).clickable(onClickLabel = "Open now playing", onClick = showNowPlaying),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SongArtwork(artwork, Modifier.size(46.dp), "Album artwork")
                    Column(Modifier.weight(1f)) {
                        Text(state.title.ifBlank { "Now playing" }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium)
                        listOf(state.artist, state.album).filter(String::isNotBlank).joinToString(" · ")
                            .takeIf(String::isNotEmpty)?.let {
                                Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall)
                            }
                    }
                }
                IconAction(Icons.Filled.QueueMusic, "Queue (${state.queue.size})", action = showQueue)
            }
            if (state.duration > 0L && !state.loading) {
                LinearProgressIndicator(
                    progress = { (state.position.toDouble() / state.duration).toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                )
            }
            PlaybackTransport(state, controller)
            if (state.loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
fun NowPlayingDialog(
    state: PlaybackState,
    controller: MediaController?,
    artwork: ImageBitmap?,
    showInfo: (() -> Unit)?,
    showQueue: () -> Unit,
    close: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Now playing") },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SongArtwork(artwork, Modifier.size(196.dp), "Album artwork")
                Text(state.title.ifBlank { "Now playing" }, style = MaterialTheme.typography.headlineSmall)
                state.artist.takeIf(String::isNotBlank)?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
                state.album.takeIf(String::isNotBlank)?.let {
                    Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                PlaybackSeek(state, controller)
                PlaybackTransport(state, controller)
                if (state.loading) Text("Buffering…")
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        dismissButton = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                showInfo?.let { IconAction(Icons.Filled.Info, "Song info", action = it) }
                IconAction(Icons.Filled.QueueMusic, "Open play queue", action = showQueue)
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("Done") } },
    )
}

@Composable
private fun PlaybackSeek(state: PlaybackState, controller: MediaController?) {
    if (state.duration <= 0L) return
    var scrub by remember(state.mediaId, state.activeIndex) { mutableStateOf<Float?>(null) }
    Column {
        Slider(
            value = scrub ?: (state.position.toDouble() / state.duration).toFloat().coerceIn(0f, 1f),
            onValueChange = { scrub = it },
            onValueChangeFinished = {
                scrub?.let { controller?.seekTo((it * state.duration).toLong()) }
                scrub = null
            },
            enabled = state.seekable,
        )
        Text("${DateUtils.formatElapsedTime(state.position / 1000)} / ${DateUtils.formatElapsedTime(state.duration / 1000)}",
            style = MaterialTheme.typography.bodySmall)
    }
}

internal fun repeatModeLabel(repeat: Int) = when (repeat) {
    Player.REPEAT_MODE_ONE -> "Repeat one"
    Player.REPEAT_MODE_ALL -> "Repeat all"
    else -> "Repeat off"
}

internal fun nextRepeatMode(repeat: Int) = when (repeat) {
    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ONE
    Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_ALL
    else -> Player.REPEAT_MODE_OFF
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlaybackTransport(state: PlaybackState, controller: MediaController?) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically) {
            IconAction(Icons.Filled.SkipPrevious, "Previous", state.previous) { controller?.seekToPreviousMediaItem() }
            FilledIconButton(enabled = state.hasMedia && controller != null, onClick = {
                controller?.let {
                    when {
                        it.playerError != null || it.playbackState == Player.STATE_IDLE -> {
                            it.prepare()
                            it.play()
                        }
                        it.playbackState == Player.STATE_ENDED -> {
                            it.seekToDefaultPosition()
                            it.play()
                        }
                        it.playWhenReady -> it.pause()
                        else -> it.play()
                    }
                }
            }) {
                when {
                    state.error != null -> Icon(Icons.Filled.Refresh, contentDescription = "Retry playback")
                    state.playing -> Icon(Icons.Filled.Pause, contentDescription = "Pause")
                    else -> Icon(Icons.Filled.PlayArrow, contentDescription = "Play")
                }
            }
            IconAction(Icons.Filled.SkipNext, "Next", state.next) { controller?.seekToNextMediaItem() }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            FilterChip(
                selected = state.shuffle,
                enabled = controller != null,
                onClick = { controller?.shuffleModeEnabled = !state.shuffle },
                label = { Text(if (state.shuffle) "Shuffle on" else "Shuffle off") },
                leadingIcon = { Icon(Icons.Filled.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp)) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    selectedLeadingIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ),
            )
            val label = repeatModeLabel(state.repeat)
            FilterChip(
                selected = state.repeat != Player.REPEAT_MODE_OFF,
                enabled = controller != null,
                onClick = { controller?.repeatMode = nextRepeatMode(state.repeat) },
                label = { Text(label) },
                modifier = Modifier.semantics { stateDescription = label },
                leadingIcon = {
                    Icon(if (state.repeat == Player.REPEAT_MODE_ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                        contentDescription = null, modifier = Modifier.size(18.dp))
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    selectedLeadingIconColor = MaterialTheme.colorScheme.onTertiaryContainer,
                ),
            )
        }
    }
}
