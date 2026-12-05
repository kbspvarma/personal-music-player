package com.personalmusic.player.ui

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import com.personalmusic.player.drive.DriveConsentRequired
import kotlinx.coroutines.delay

data class PlaybackState(
    val hasMedia: Boolean = false,
    val mediaId: String? = null,
    val title: String = "",
    val position: Long = 0L,
    val duration: Long = 0L,
    val playing: Boolean = false,
    val loading: Boolean = false,
    val seekable: Boolean = false,
    val previous: Boolean = false,
    val next: Boolean = false,
    val shuffle: Boolean = false,
    val repeat: Int = Player.REPEAT_MODE_OFF,
    val queue: List<String> = emptyList(),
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
        getMediaItemAt(index).mediaMetadata.title?.toString() ?: "Track ${index + 1}"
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
    showQueue: () -> Unit,
    showInfo: (() -> Unit)?,
) {
    Surface(tonalElevation = 4.dp) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(state.title.ifBlank { "Now playing" }, Modifier.weight(1f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                showInfo?.let { IconAction(Icons.Filled.Info, "Now playing info", action = it) }
                TextButton(onClick = showQueue) { IconLabel(Icons.Filled.QueueMusic, "Queue (${state.queue.size})") }
            }
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            var scrub by remember(state.mediaId) { mutableStateOf<Float?>(null) }
            if (state.duration > 0) {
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
            if (state.loading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text("Buffering…", style = MaterialTheme.typography.bodySmall)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically) {
                IconToggleButton(checked = state.shuffle, onCheckedChange = { controller?.shuffleModeEnabled = it }) {
                    Icon(Icons.Filled.Shuffle, contentDescription = if (state.shuffle) "Shuffle on" else "Shuffle off")
                }
                IconAction(Icons.Filled.SkipPrevious, "Previous", state.previous) { controller?.seekToPreviousMediaItem() }
                FilledIconButton(enabled = state.hasMedia, onClick = {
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
                IconButton(onClick = {
                    controller?.repeatMode = when (state.repeat) {
                        Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ONE
                        Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_ALL
                        else -> Player.REPEAT_MODE_OFF
                    }
                }) {
                    val description = when (state.repeat) {
                        Player.REPEAT_MODE_ONE -> "Repeat one"
                        Player.REPEAT_MODE_ALL -> "Repeat all"
                        else -> "Repeat off"
                    }
                    Icon(
                        if (state.repeat == Player.REPEAT_MODE_ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                        contentDescription = description,
                        tint = if (state.repeat == Player.REPEAT_MODE_OFF) MaterialTheme.colorScheme.onSurfaceVariant
                            else MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QueueDialog(state: PlaybackState, controller: MediaController?, close: () -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Play queue") },
        text = {
            if (state.queue.isEmpty()) {
                Text("Add songs to start a queue.")
            } else {
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(state.queue.size) { index ->
                        Column {
                            TextButton(onClick = {
                                controller?.let {
                                    it.seekToDefaultPosition(index)
                                    it.prepare()
                                    it.play()
                                }
                            }) {
                                IconLabel(Icons.Filled.PlayArrow,
                                    if (state.activeIndex == index) "Current · ${state.queue[index]}" else state.queue[index])
                            }
                            FlowRow {
                                TextButton(enabled = index > 0, onClick = { controller?.moveMediaItem(index, index - 1) }) {
                                    IconLabel(Icons.Filled.KeyboardArrowUp, "Move up")
                                }
                                TextButton(enabled = index < state.queue.lastIndex,
                                    onClick = { controller?.moveMediaItem(index, index + 1) }) { IconLabel(Icons.Filled.KeyboardArrowDown, "Move down") }
                                TextButton(onClick = { controller?.removeMediaItem(index) }) { IconLabel(Icons.Filled.Delete, "Remove") }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { IconLabel(Icons.Filled.Check, "Done") } },
    )
}
