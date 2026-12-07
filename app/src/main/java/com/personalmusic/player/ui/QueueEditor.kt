package com.personalmusic.player.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VerticalAlignTop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.session.MediaController

@Composable
fun QueueDialog(state: PlaybackState, controller: MediaController?, close: () -> Unit) {
    val canEdit = controller?.isCommandAvailable(Player.COMMAND_CHANGE_MEDIA_ITEMS) == true
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Play queue (${state.queue.size})") },
        text = {
            if (state.queue.isEmpty()) {
                Text("Add songs to start a queue.")
            } else {
                QueueEditor(
                    songs = state.queue,
                    activeIndex = state.activeIndex,
                    canEdit = canEdit,
                    play = { index ->
                        controller?.let {
                            it.seekToDefaultPosition(index)
                            it.prepare()
                            it.play()
                        }
                    },
                    move = { from, to -> controller?.moveMediaItem(from, to) },
                    remove = { index -> controller?.removeMediaItem(index) },
                )
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("Done") } },
    )
}

private data class QueueDrag(val from: Int, val to: Int, val pointerY: Float)

private fun LazyListLayoutInfo.dropIndex(y: Float): Int? =
    visibleItemsInfo.minByOrNull { item -> kotlin.math.abs(y - item.offset - item.size / 2f) }?.index

@Composable
internal fun QueueEditor(
    songs: List<QueueSong>,
    activeIndex: Int,
    canEdit: Boolean,
    play: (Int) -> Unit,
    move: (Int, Int) -> Unit,
    remove: (Int) -> Unit,
) {
    val listState = rememberLazyListState()
    val moveCurrent by rememberUpdatedState(move)
    var drag by remember(songs, canEdit) { mutableStateOf<QueueDrag?>(null) }
    val density = LocalDensity.current
    val edge = with(density) { 42.dp.toPx() }
    val speed = with(density) { 12.dp.toPx() }
    val handleWidth = with(density) { 44.dp.toPx() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    LaunchedEffect(drag?.from, edge, speed) {
        while (drag != null) {
            withFrameNanos { }
            val active = drag ?: break
            val layout = listState.layoutInfo
            val scroll = when {
                active.pointerY < layout.viewportStartOffset + edge -> -speed
                active.pointerY > layout.viewportEndOffset - edge -> speed
                else -> 0f
            }
            if (scroll != 0f) {
                listState.scrollBy(scroll)
                drag?.let { pending ->
                    val destination = listState.layoutInfo.dropIndex(pending.pointerY) ?: pending.to
                    drag = pending.copy(to = destination)
                }
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (canEdit) Text("Drag the handle to reorder songs.", style = MaterialTheme.typography.bodySmall)
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).pointerInput(songs, canEdit, rtl, handleWidth) {
                if (!canEdit) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val fromHandle = if (rtl) down.position.x >= size.width - handleWidth else down.position.x < handleWidth
                    if (!fromHandle) return@awaitEachGesture
                    val from = listState.layoutInfo.visibleItemsInfo.firstOrNull {
                        down.position.y >= it.offset && down.position.y < it.offset + it.size
                    }?.index ?: return@awaitEachGesture
                    down.consume()
                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (change.isConsumed) break
                            change.consume()
                            if (!change.pressed) {
                                val finished = drag
                                if (finished != null && finished.from != finished.to) moveCurrent(finished.from, finished.to)
                                break
                            }
                            val y = change.position.y
                            if (drag != null || kotlin.math.abs(y - down.position.y) >= viewConfiguration.touchSlop) {
                                val destination = listState.layoutInfo.dropIndex(y) ?: drag?.to ?: from
                                drag = QueueDrag(from, destination, y)
                            }
                        }
                    } finally {
                        drag = null
                    }
                }
            },
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            items(songs.size) { index ->
                val activeDrag = drag
                val landing = activeDrag?.takeIf { it.to == index && it.from != index }
                val song = songs[index]
                if (landing != null && landing.from > index) QueueInsertionLine()
                QueueRow(song, index == activeIndex, activeDrag?.from == index, canEdit, index > 0,
                    play = { play(index) }, moveToTop = { move(index, 0) }, remove = { remove(index) })
                if (landing != null && landing.from < index) QueueInsertionLine()
            }
        }
    }
}

@Composable
private fun QueueInsertionLine() {
    HorizontalDivider(thickness = 3.dp, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun QueueRow(
    song: QueueSong,
    current: Boolean,
    dragging: Boolean,
    canEdit: Boolean,
    canMoveToTop: Boolean,
    play: () -> Unit,
    moveToTop: () -> Unit,
    remove: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth().semantics {
            if (canEdit && canMoveToTop) customActions = listOf(
                CustomAccessibilityAction("Move ${song.title} to top") { moveToTop(); true },
            )
        },
        shape = MaterialTheme.shapes.medium,
        color = when {
            dragging -> colors.tertiaryContainer
            current -> colors.primaryContainer
            else -> colors.surfaceContainerHigh
        },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (canEdit) {
                Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.DragHandle, contentDescription = "Drag ${song.title}")
                }
            }
            TextButton(onClick = play, modifier = Modifier.weight(1f)) {
                Column(Modifier.fillMaxWidth()) {
                    Text(song.title, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val detail = listOfNotNull("Now playing".takeIf { current }, song.artist.takeIf(String::isNotBlank))
                        .joinToString(" · ")
                    if (detail.isNotBlank()) Text(detail, color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (canEdit) {
                Box {
                    IconAction(Icons.Filled.MoreVert, "Queue options for ${song.title}") { menuOpen = true }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("Move to top") },
                            leadingIcon = { Icon(Icons.Filled.VerticalAlignTop, contentDescription = null) },
                            enabled = canMoveToTop,
                            onClick = { menuOpen = false; moveToTop() },
                        )
                        DropdownMenuItem(
                            text = { Text("Remove from queue") },
                            leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                            onClick = { menuOpen = false; remove() },
                        )
                    }
                }
            } else {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.padding(end = 12.dp))
            }
        }
    }
}
