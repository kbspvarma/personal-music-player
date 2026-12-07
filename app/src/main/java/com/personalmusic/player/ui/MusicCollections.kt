package com.personalmusic.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.personalmusic.player.library.Playlist

internal fun songCount(count: Int): String = if (count == 1) "1 song" else "$count songs"

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CollectionHeader(
    title: String,
    count: Int,
    favourites: Boolean,
    canPlay: Boolean,
    play: (shuffle: Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val accent = if (favourites) colors.primaryContainer else colors.tertiaryContainer
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = colors.surfaceContainerHigh,
    ) {
        Column(
            Modifier.background(Brush.horizontalGradient(listOf(accent, colors.surfaceContainerHigh))).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = MaterialTheme.shapes.medium,
                    color = if (favourites) colors.primary else colors.tertiary,
                    contentColor = if (favourites) colors.onPrimary else colors.onTertiary) {
                    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                        Icon(if (favourites) Icons.Filled.Favorite else Icons.Filled.PlaylistPlay, contentDescription = null)
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleLarge)
                    Text(songCount(count), style = MaterialTheme.typography.bodyMedium)
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = canPlay, onClick = { play(false) }) { IconLabel(Icons.Filled.PlayArrow, "Play all") }
                OutlinedButton(enabled = canPlay, onClick = { play(true) }) { IconLabel(Icons.Filled.Shuffle, "Shuffle") }
            }
        }
    }
}

@Composable
internal fun PlaylistCards(
    playlists: List<Playlist>,
    membershipCounts: Map<Long, Int>,
    selectedId: Long?,
    select: (Playlist) -> Unit,
) {
    if (playlists.isEmpty()) return
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(playlists, key = Playlist::id) { playlist ->
            val active = selectedId == playlist.id
            val color = MaterialTheme.colorScheme
            Card(
                onClick = { select(playlist) },
                modifier = Modifier.width(156.dp).semantics { selected = active },
                colors = CardDefaults.cardColors(
                    containerColor = if (active) color.tertiaryContainer else color.surfaceContainerHigh,
                    contentColor = if (active) color.onTertiaryContainer else color.onSurface,
                ),
            ) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(if (active) Icons.Filled.Check else Icons.Filled.PlaylistPlay, contentDescription = null)
                    Text(playlist.name, style = MaterialTheme.typography.titleSmall, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    Text(songCount(membershipCounts[playlist.id] ?: 0), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
