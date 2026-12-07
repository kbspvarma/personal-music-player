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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddToQueue
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.SyncProblem
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.personalmusic.player.library.AudioDetails
import com.personalmusic.player.library.Playlist
import com.personalmusic.player.library.Track
import com.personalmusic.player.playback.mediaItem

private enum class Section(val label: String, val icon: ImageVector) {
    Songs("Songs", Icons.Filled.MusicNote),
    Favourites("Favourites", Icons.Filled.Favorite),
    Playlists("Playlists", Icons.Filled.PlaylistPlay),
    Offline("Offline", Icons.Filled.CloudDownload),
    History("History", Icons.Filled.History),
}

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
    val localImport by model.localImport.collectAsStateWithLifecycle()
    val driveImport by model.driveImport.collectAsStateWithLifecycle()
    var sectionName by rememberSaveable { mutableStateOf(Section.Songs.name) }
    val section = Section.valueOf(sectionName)
    var query by rememberSaveable { mutableStateOf("") }
    var playlistId by rememberSaveable { mutableStateOf<Long?>(null) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var showingQueue by rememberSaveable { mutableStateOf(false) }
    var showingNowPlaying by rememberSaveable { mutableStateOf(false) }
    var favouritesByArtist by rememberSaveable { mutableStateOf(false) }
    var editingPlaylist by remember { mutableStateOf(false) }
    var playlistDraft by remember { mutableStateOf<Playlist?>(null) }
    var addTrack by remember { mutableStateOf<Track?>(null) }
    var infoTrackId by rememberSaveable { mutableStateOf<String?>(null) }
    val playlist = library.playlists.firstOrNull { it.id == playlistId }
    val snackbar = remember { SnackbarHostState() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { model.import(it) }
    val playback = rememberPlayback(controller)
    val tracks = remember(library, settings.account, downloads, section, playlistId, query, favouritesByArtist) {
        val visible = library.visibleTracks(section, settings.account, downloads, playlistId, query.trim())
        if (section == Section.Favourites && favouritesByArtist) {
            visible.sortedWith(compareBy<Track, String>(String.CASE_INSENSITIVE_ORDER) { it.artist }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title })
        } else visible
    }
    val playableTracks = remember(tracks, downloads, settings.account) {
        tracks.filter { it.available(settings.account, downloads[it.id] ?: DownloadStatus()) }
    }
    val membershipCounts = remember(library.memberships) { library.memberships.groupingBy { it.playlistId }.eachCount() }
    val playingTrack = remember(library.tracks, playback.mediaId) {
        library.tracks.firstOrNull { it.id == playback.mediaId }
    }
    val savedCopy = downloads[playingTrack?.id]?.saved == true
    var playingDetails by remember(playingTrack, savedCopy) { mutableStateOf<AudioDetails?>(null) }
    LaunchedEffect(playingTrack, savedCopy) {
        playingDetails = playingTrack?.let { model.songDetails(it, savedCopy) }
    }
    val nowPlaying = playback.copy(
        title = playback.title.ifBlank { playingDetails?.title ?: playingTrack?.title.orEmpty() },
        artist = playback.artist.ifBlank { playingDetails?.artist ?: playingTrack?.artist.orEmpty() },
        album = playback.album.ifBlank { playingDetails?.album.orEmpty() },
    )
    val artwork = rememberSongArtwork(playback.artwork ?: playingDetails?.artwork)

    fun playTracks(index: Int, shuffle: Boolean? = null) {
        if (index !in playableTracks.indices) return
        controller?.let {
            if (shuffle != null) it.shuffleModeEnabled = shuffle
            it.setMediaItems(playableTracks.map(Track::mediaItem), index, C.TIME_UNSET)
            it.prepare()
            it.play()
        }
    }

    fun playCollection(shuffle: Boolean) = playTracks(
        if (shuffle) playableTracks.indices.randomOrNull() ?: 0 else 0, shuffle,
    )

    LaunchedEffect(model, snackbar) {
        model.message.collectLatest { text ->
            if (text != null) {
                snackbar.showSnackbar(text)
                if (model.message.value == text) model.message.value = null
            }
        }
    }

    val dark = settings.theme == AppTheme.Dark || (settings.theme == AppTheme.System && isSystemInDarkTheme())
    MaterialTheme(colorScheme = if (dark) tuneSphereDark else tuneSphereLight) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                if (playback.hasMedia || playback.error != null) {
                    PlayerBar(nowPlaying, controller, artwork,
                        showNowPlaying = { showingNowPlaying = true }, showQueue = { showingQueue = true })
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
                            IconAction(Icons.Filled.Settings, "Settings") { settingsOpen = true }
                        }
                        Button(onClick = { picker.launch(arrayOf("audio/*")) }, enabled = localImport?.running != true) {
                            IconLabel(Icons.Filled.FolderOpen, "Add local music")
                        }
                        localImport?.let { LocalImportCard(it) { model.localImport.value = null } }
                        driveImport?.takeIf { !settingsOpen && it.issues.isNotEmpty() }?.let {
                            DriveImportStatus(it) { model.driveImport.value = null }
                        }
                        OutlinedTextField(query, { query = it }, label = { Text("Search music") },
                            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                            singleLine = true, modifier = Modifier.fillMaxWidth())
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Section.entries.forEach { candidate ->
                                FilterChip(section == candidate, { sectionName = candidate.name }, { Text(candidate.label) },
                                    leadingIcon = { Icon(candidate.icon, contentDescription = null, modifier = Modifier.size(18.dp)) })
                            }
                        }
                        if (playbackFailed) Text("Playback service unavailable. Reopen TuneSphere to reconnect.",
                            color = MaterialTheme.colorScheme.error)
                    }
                }
                if (section == Section.Playlists) {
                    item {
                        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            PlaylistCards(library.playlists, membershipCounts, playlistId) { playlistId = it.id }
                            if (playlist != null) CollectionHeader(playlist.name, tracks.size, favourites = false,
                                canPlay = controller != null && playableTracks.isNotEmpty(), play = ::playCollection)
                            FlowRow {
                                TextButton(onClick = { playlistDraft = null; editingPlaylist = true }) {
                                    IconLabel(Icons.Filled.PlaylistAdd, "New playlist")
                                }
                                if (playlist != null) {
                                    TextButton(onClick = { playlistDraft = playlist; editingPlaylist = true }) { IconLabel(Icons.Filled.Edit, "Rename playlist") }
                                    var confirmDelete by remember(playlist.id) { mutableStateOf(false) }
                                    TextButton(onClick = { confirmDelete = true }) { IconLabel(Icons.Filled.Delete, "Delete playlist") }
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
                if (section == Section.Favourites) {
                    item {
                        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            CollectionHeader("Favourites", tracks.size, favourites = true,
                                canPlay = controller != null && playableTracks.isNotEmpty(), play = ::playCollection)
                            if (tracks.size > 1) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(!favouritesByArtist, { favouritesByArtist = false }, { Text("By title") })
                                FilterChip(favouritesByArtist, { favouritesByArtist = true }, { Text("By artist") })
                            }
                        }
                    }
                }
                if (section == Section.History && library.history.isNotEmpty()) {
                    item {
                        var confirmClear by remember { mutableStateOf(false) }
                        TextButton(onClick = { confirmClear = true }, modifier = Modifier.padding(horizontal = 8.dp)) {
                            IconLabel(Icons.Filled.Delete, "Clear history")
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
                        track.id == playback.mediaId, play = { playTracks(playableTracks.indexOf(track)) }) {
                        DropdownMenuItem(text = { Text("Show info") }, leadingIcon = { Icon(Icons.Filled.Info, null) },
                            onClick = { close(); infoTrackId = track.id })
                        DropdownMenuItem(
                            leadingIcon = { Icon(if (track.id in library.favourites) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, null) },
                            text = { Text(if (track.id in library.favourites) "Remove from favourites" else "Add to favourites") },
                            onClick = { close(); model.favourite(track.id, track.id !in library.favourites) },
                        )
                        DropdownMenuItem(text = { Text("Add to playlist") }, leadingIcon = { Icon(Icons.Filled.PlaylistAdd, null) }, onClick = { close(); addTrack = track })
                        if (section == Section.Playlists && playlist != null) {
                            DropdownMenuItem(text = { Text("Remove from this playlist") }, leadingIcon = { Icon(Icons.Filled.Remove, null) },
                                onClick = { close(); model.removeFromPlaylist(playlist.id, track.id) })
                        }
                        DropdownMenuItem(text = { Text("Add to queue") }, leadingIcon = { Icon(Icons.Filled.AddToQueue, null) }, enabled = canPlay,
                            onClick = { close(); controller?.addMediaItem(track.mediaItem()) })
                        if (download.saved) {
                            DropdownMenuItem(text = { Text("Remove offline copy") }, leadingIcon = { Icon(Icons.Filled.Delete, null) }, enabled = !download.working,
                                onClick = { close(); model.removeDownload(track.id) })
                        } else if (track.driveAccount != null && track.driveAccount == settings.account) {
                            DropdownMenuItem(text = { Text(if (download.error == null) "Download for offline playback" else "Retry download") },
                                leadingIcon = { Icon(if (download.error == null) Icons.Filled.CloudDownload else Icons.Filled.Refresh, null) },
                                enabled = !download.working, onClick = { close(); model.download(track) })
                        }
                    }
                }
            }
        }
        if (settingsOpen) SettingsDialog(settings, model, busy, driveImport, pickAccount) { settingsOpen = false }
        library.tracks.firstOrNull { it.id == infoTrackId }?.let { track ->
            SongInfoDialog(track, downloads[track.id] ?: DownloadStatus(),
                playback.duration.takeIf { playback.mediaId == track.id }, model::songDetails) { infoTrackId = null }
        }
        if (showingNowPlaying && nowPlaying.hasMedia) {
            NowPlayingDialog(
                nowPlaying, controller, artwork,
                showInfo = playingTrack?.let { track -> { showingNowPlaying = false; infoTrackId = track.id } },
                showQueue = { showingNowPlaying = false; showingQueue = true },
                close = { showingNowPlaying = false },
            )
        }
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
                                IconLabel(Icons.Filled.PlaylistAdd, entry.name)
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { addTrack = null }) { IconLabel(Icons.Filled.Close, "Close") } },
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
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(if (current) Icons.Filled.MusicNote else Icons.Filled.PlayArrow, contentDescription = null)
                Column(Modifier.weight(1f)) {
                    Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (current) MaterialTheme.colorScheme.primary else Color.Unspecified)
                    val details = listOfNotNull(track.artist.ifBlank { null }, state).joinToString(" · ")
                    if (details.isNotEmpty()) Text(details, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (favourite) Icon(Icons.Filled.Favorite, contentDescription = "Favourite",
            tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
        Box {
            IconAction(Icons.Filled.MoreVert, "More options for ${track.title}") { expanded = true }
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
    driveImport: DriveImportFeedback?,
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
                        val icon = when (theme) {
                            AppTheme.System -> Icons.Filled.Smartphone
                            AppTheme.Light -> Icons.Filled.LightMode
                            AppTheme.Dark -> Icons.Filled.DarkMode
                        }
                        FilterChip(settings.theme == theme, { model.appearance(theme, settings.label) }, { Text(theme.name) },
                            leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp)) })
                    }
                }
                OutlinedTextField(label, { label = it.take(48) }, label = { Text("Display name") }, singleLine = true)
                TextButton(enabled = label.trim() != settings.label, onClick = { model.appearance(settings.theme, label) }) {
                    IconLabel(Icons.Filled.Save, "Save display name")
                }
                HorizontalDivider()
                Text("Google Drive", style = MaterialTheme.typography.titleMedium)
                Text(settings.account ?: "Connect a Google account to stream or download music from Drive.")
                Button(onClick = pickAccount, enabled = !busy) {
                    IconLabel(Icons.Filled.Person, if (settings.account == null) "Connect account" else "Reconnect account")
                }
                if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                driveImport?.let { DriveImportStatus(it) { model.driveImport.value = null } }
                if (settings.account != null) {
                    OutlinedTextField(folders, { folders = it }, label = { Text("Drive folder links or IDs") },
                        supportingText = { Text("Enter one folder per line. Subfolders are included.") },
                        modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 4)
                    FlowRow {
                        TextButton(onClick = { model.saveFolders(folders) }, enabled = !busy) { IconLabel(Icons.Filled.Save, "Save folders") }
                        TextButton(onClick = model::refreshDrive, enabled = !busy) { IconLabel(Icons.Filled.Refresh, "Refresh") }
                        TextButton(onClick = model::disconnect, enabled = !busy) { IconLabel(Icons.Filled.SyncProblem, "Disconnect") }
                    }
                }
                if (busy) Text("Connecting or reading Drive…")
            }
        },
        confirmButton = { TextButton(onClick = close) { IconLabel(Icons.Filled.Check, "Done") } },
    )
}

@Composable
private fun PlaylistEditor(playlist: Playlist?, close: () -> Unit, save: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(playlist?.name.orEmpty()) }
    AlertDialog(onDismissRequest = close, title = { Text(if (playlist == null) "New playlist" else "Rename playlist") },
        text = { OutlinedTextField(name, { name = it.take(80) }, label = { Text("Name") }, singleLine = true) },
        confirmButton = { TextButton(onClick = { save(name) }, enabled = name.isNotBlank()) { IconLabel(Icons.Filled.Save, "Save") } },
        dismissButton = { TextButton(onClick = close) { IconLabel(Icons.Filled.Close, "Cancel") } })
}

@Composable
private fun ConfirmDialog(title: String, close: () -> Unit, confirm: () -> Unit) {
    AlertDialog(onDismissRequest = close, title = { Text(title) },
        confirmButton = { TextButton(onClick = confirm) { IconLabel(Icons.Filled.Check, "Confirm") } },
        dismissButton = { TextButton(onClick = close) { IconLabel(Icons.Filled.Close, "Cancel") } })
}
