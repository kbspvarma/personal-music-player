package com.personalmusic.player.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.session.MediaController
import androidx.work.WorkInfo
import kotlinx.coroutines.flow.collectLatest
import com.personalmusic.player.AppTheme
import com.personalmusic.player.Settings
import com.personalmusic.player.drive.OfflineDownloads
import com.personalmusic.player.library.Playlist
import com.personalmusic.player.library.Track
import com.personalmusic.player.playback.mediaItem

private enum class Section(val label: String) {
    Songs("Songs"), Favourites("Favourites"), Playlists("Playlists"), Offline("Offline"), History("History"),
}

private val day = lightColorScheme(primary = Color(0xFF28596D), secondary = Color(0xFF436459))
private val night = darkColorScheme(primary = Color(0xFF9ED1E7), secondary = Color(0xFFABD0BE))

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TuneSphereScreen(
    model: LibraryViewModel,
    controller: MediaController?,
    playbackFailed: Boolean,
    pickAccount: () -> Unit,
) {
    val settings by model.settings.collectAsStateWithLifecycle()
    val library by model.library.collectAsStateWithLifecycle()
    val downloads by model.downloads.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    var sectionName by rememberSaveable { mutableStateOf(Section.Songs.name) }
    val section = Section.valueOf(sectionName)
    var query by rememberSaveable { mutableStateOf("") }
    var playlistId by rememberSaveable { mutableStateOf<Long?>(null) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var showingQueue by rememberSaveable { mutableStateOf(false) }
    var editingPlaylist by remember { mutableStateOf(false) }
    var playlistDraft by remember { mutableStateOf<Playlist?>(null) }
    var addTrack by remember { mutableStateOf<Track?>(null) }
    val playlist = library.playlists.firstOrNull { it.id == playlistId }
    val snackbar = remember { SnackbarHostState() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { model.import(it) }
    val playback = rememberPlayback(controller)
    val tracks = remember(library, settings.account, downloads, section, playlistId, query) {
        library.visibleTracks(section, settings.account, downloads, playlistId, query.trim())
    }

    LaunchedEffect(model, snackbar) {
        model.message.collectLatest { text ->
            if (text != null) {
                snackbar.showSnackbar(text)
                if (model.message.value == text) model.message.value = null
            }
        }
    }

    val dark = settings.theme == AppTheme.Dark || (settings.theme == AppTheme.System && isSystemInDarkTheme())
    MaterialTheme(colorScheme = if (dark) night else day) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                if (playback.hasMedia || playback.error != null) {
                    PlayerBar(playback, controller, { showingQueue = true })
                }
            },
        ) { padding ->
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                item {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(settings.label, Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
                            TextButton(onClick = { settingsOpen = true }) { Text("Settings") }
                        }
                        Button(onClick = { picker.launch(arrayOf("audio/*")) }) { Text("Add local music") }
                        OutlinedTextField(query, { query = it }, label = { Text("Search music") },
                            singleLine = true, modifier = Modifier.fillMaxWidth())
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Section.entries.forEach { candidate ->
                                FilterChip(section == candidate, { sectionName = candidate.name }, { Text(candidate.label) })
                            }
                        }
                        if (playbackFailed) Text("Playback service unavailable. Reopen TuneSphere to reconnect.",
                            color = MaterialTheme.colorScheme.error)
                    }
                }
                if (section == Section.Playlists) {
                    item {
                        Column(Modifier.padding(horizontal = 16.dp)) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                library.playlists.forEach { entry ->
                                    FilterChip(playlistId == entry.id, { playlistId = entry.id }, { Text(entry.name) })
                                }
                            }
                            FlowRow {
                                TextButton(onClick = { playlistDraft = null; editingPlaylist = true }) { Text("New playlist") }
                                if (playlist != null) {
                                    TextButton(onClick = { playlistDraft = playlist; editingPlaylist = true }) { Text("Rename playlist") }
                                    var confirmDelete by remember(playlist.id) { mutableStateOf(false) }
                                    TextButton(onClick = { confirmDelete = true }) { Text("Delete playlist") }
                                    if (confirmDelete) ConfirmDialog("Delete ${playlist.name}?", { confirmDelete = false }) {
                                        model.deletePlaylist(playlist.id)
                                        playlistId = null
                                        confirmDelete = false
                                    }
                                }
                            }
                        }
                    }
                }
                if (section == Section.History && library.history.isNotEmpty()) {
                    item {
                        var confirmClear by remember { mutableStateOf(false) }
                        TextButton(onClick = { confirmClear = true }, modifier = Modifier.padding(horizontal = 8.dp)) {
                            Text("Clear history")
                        }
                        if (confirmClear) ConfirmDialog("Clear listening history?", { confirmClear = false }) {
                            model.clearHistory()
                            confirmClear = false
                        }
                    }
                }
                if (tracks.isEmpty()) {
                    item {
                        val empty = when {
                            query.isNotBlank() -> "No matching tracks."
                            section == Section.Songs -> "Add local music or connect Google Drive in Settings."
                            section == Section.Favourites -> "Favourite a track from its menu to find it here."
                            section == Section.Playlists && playlist == null -> "Select or create a playlist."
                            section == Section.Playlists -> "Add tracks from the menu next to a song."
                            section == Section.Offline -> "Download a Drive track from its menu to play it offline."
                            else -> "Tracks you play will appear here."
                        }
                        Text(empty, Modifier.padding(16.dp))
                    }
                }
                items(tracks, key = { it.id }) { track ->
                    val download = downloads[track.id] ?: DownloadStatus()
                    val canPlay = controller != null && track.available(settings.account, download)
                    TrackRow(track, download, track.id in library.favourites, canPlay,
                        track.id == playback.mediaId, play = {
                            controller?.let {
                                val queue = tracks.filter { item ->
                                    item.available(settings.account, downloads[item.id] ?: DownloadStatus())
                                }
                                it.setMediaItems(queue.map(Track::mediaItem), queue.indexOf(track), C.TIME_UNSET)
                                it.prepare()
                                it.play()
                            }
                        }) {
                        DropdownMenuItem(
                            text = { Text(if (track.id in library.favourites) "Remove from favourites" else "Add to favourites") },
                            onClick = { close(); model.favourite(track.id, track.id !in library.favourites) },
                        )
                        DropdownMenuItem(text = { Text("Add to playlist") }, onClick = { close(); addTrack = track })
                        if (section == Section.Playlists && playlist != null) {
                            DropdownMenuItem(text = { Text("Remove from this playlist") },
                                onClick = { close(); model.removeFromPlaylist(playlist.id, track.id) })
                        }
                        DropdownMenuItem(text = { Text("Add to queue") }, enabled = canPlay,
                            onClick = { close(); controller?.addMediaItem(track.mediaItem()) })
                        if (download.saved) {
                            DropdownMenuItem(text = { Text("Remove offline copy") }, enabled = !download.working,
                                onClick = { close(); model.removeDownload(track.id) })
                        } else if (track.driveAccount != null && track.driveAccount == settings.account) {
                            DropdownMenuItem(text = { Text(if (download.error == null) "Download for offline playback" else "Retry download") },
                                enabled = !download.working, onClick = { close(); model.download(track) })
                        }
                    }
                }
            }
        }
        if (settingsOpen) SettingsDialog(settings, model, busy, pickAccount) { settingsOpen = false }
        if (showingQueue) QueueDialog(playback, controller) { showingQueue = false }
        if (editingPlaylist) PlaylistEditor(playlistDraft, { editingPlaylist = false }) { name ->
            model.savePlaylist(playlistDraft, name)
            editingPlaylist = false
        }
        addTrack?.let { track ->
            AlertDialog(
                onDismissRequest = { addTrack = null },
                title = { Text("Add to playlist") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        if (library.playlists.isEmpty()) Text("Create a playlist first.")
                        library.playlists.forEach { entry ->
                            TextButton(onClick = { model.addToPlaylist(entry.id, track.id); addTrack = null }) {
                                Text(entry.name)
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { addTrack = null }) { Text("Close") } },
            )
        }
    }
}

private fun Track.available(account: String?, download: DownloadStatus): Boolean =
    driveAccount == null || driveAccount == account || download.saved

private fun LibraryState.visibleTracks(
    section: Section,
    account: String?,
    downloads: Map<String, DownloadStatus>,
    playlist: Long?,
    query: String,
): List<Track> {
    val byId = tracks.associateBy(Track::id)
    val result = when (section) {
        Section.Songs -> tracks.filter { it.inLibrary && (it.driveAccount == null || account == it.driveAccount) }
        Section.Favourites -> tracks.filter { it.id in favourites }
        Section.Playlists -> memberships.asSequence().filter { it.playlistId == playlist }
            .mapNotNull { byId[it.trackId] }.toList()
        Section.Offline -> tracks.filter { downloads[it.id]?.let { status -> status.saved || status.working || status.error != null } == true }
        Section.History -> history.mapNotNull { byId[it.trackId] }
    }
    return result.filter { it.title.contains(query, ignoreCase = true) || it.artist.contains(query, ignoreCase = true) }
}

private class MenuScope(val close: () -> Unit)

@Composable
private fun TrackRow(
    track: Track,
    download: DownloadStatus,
    favourite: Boolean,
    canPlay: Boolean,
    current: Boolean,
    play: () -> Unit,
    menu: @Composable MenuScope.() -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val state = when {
        download.saved -> "Available offline"
        download.error != null -> download.error
        download.work?.state == WorkInfo.State.RUNNING -> "Downloading ${download.work.progress.getInt(OfflineDownloads.PERCENT, 0)}%"
        download.working -> "Download queued"
        track.driveAccount != null && !canPlay -> "Switch Drive account to play"
        track.driveAccount != null -> "Google Drive"
        else -> null
    }
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = play, enabled = canPlay, modifier = Modifier.weight(1f)) {
            Column(Modifier.fillMaxWidth()) {
                Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (current) MaterialTheme.colorScheme.primary else Color.Unspecified)
                val details = listOfNotNull(track.artist.ifBlank { null }, state).joinToString(" · ")
                if (details.isNotEmpty()) Text(details, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (favourite) Text("♥", color = MaterialTheme.colorScheme.primary)
        Box {
            TextButton(onClick = { expanded = true }) { Text("More") }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                MenuScope { expanded = false }.menu()
            }
        }
    }
    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsDialog(
    settings: Settings,
    model: LibraryViewModel,
    busy: Boolean,
    pickAccount: () -> Unit,
    close: () -> Unit,
) {
    var label by rememberSaveable(settings.label) { mutableStateOf(settings.label) }
    var folders by rememberSaveable(settings.account, settings.folders.joinToString("\n")) {
        mutableStateOf(settings.folders.joinToString("\n"))
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Settings") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Appearance", style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AppTheme.entries.forEach { theme ->
                        FilterChip(settings.theme == theme, { model.appearance(theme, settings.label) }, { Text(theme.name) })
                    }
                }
                OutlinedTextField(label, { label = it.take(48) }, label = { Text("Display name") }, singleLine = true)
                TextButton(enabled = label.trim() != settings.label, onClick = { model.appearance(settings.theme, label) }) {
                    Text("Save display name")
                }
                HorizontalDivider()
                Text("Google Drive", style = MaterialTheme.typography.titleMedium)
                Text(settings.account ?: "Connect a Google account to stream or download music from Drive.")
                Button(onClick = pickAccount, enabled = !busy) {
                    Text(if (settings.account == null) "Connect account" else "Choose or reconnect account")
                }
                if (settings.account != null) {
                    OutlinedTextField(folders, { folders = it }, label = { Text("Drive folder links or IDs") },
                        supportingText = { Text("Enter one folder per line. Subfolders are included.") },
                        modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 4)
                    FlowRow {
                        TextButton(onClick = { model.saveFolders(folders) }, enabled = !busy) { Text("Save folders") }
                        TextButton(onClick = model::refreshDrive, enabled = !busy) { Text("Refresh") }
                        TextButton(onClick = model::disconnect, enabled = !busy) { Text("Disconnect") }
                    }
                }
                if (busy) Text("Connecting or reading Drive…")
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("Done") } },
    )
}

@Composable
private fun PlaylistEditor(playlist: Playlist?, close: () -> Unit, save: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(playlist?.name.orEmpty()) }
    AlertDialog(onDismissRequest = close, title = { Text(if (playlist == null) "New playlist" else "Rename playlist") },
        text = { OutlinedTextField(name, { name = it.take(80) }, label = { Text("Name") }, singleLine = true) },
        confirmButton = { TextButton(onClick = { save(name) }, enabled = name.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } })
}

@Composable
private fun ConfirmDialog(title: String, close: () -> Unit, confirm: () -> Unit) {
    AlertDialog(onDismissRequest = close, title = { Text(title) },
        confirmButton = { TextButton(onClick = confirm) { Text("Confirm") } },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } })
}
