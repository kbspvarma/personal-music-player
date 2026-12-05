package com.personalmusic.player.ui

import android.app.Application
import android.content.Intent
import android.database.sqlite.SQLiteConstraintException
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import com.personalmusic.player.AppTheme
import com.personalmusic.player.drive.DriveHttpFailure
import com.personalmusic.player.drive.OfflineDownloads
import com.personalmusic.player.drive.parseFolders
import com.personalmusic.player.graph
import com.personalmusic.player.library.AudioDetails
import com.personalmusic.player.library.Favourite
import com.personalmusic.player.library.HistoryEntry
import com.personalmusic.player.library.Playlist
import com.personalmusic.player.library.PlaylistTrack
import com.personalmusic.player.library.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class LibraryState(
    val tracks: List<Track> = emptyList(),
    val favourites: Set<String> = emptySet(),
    val playlists: List<Playlist> = emptyList(),
    val memberships: List<PlaylistTrack> = emptyList(),
    val history: List<HistoryEntry> = emptyList(),
)

data class DownloadStatus(val saved: Boolean = false, val work: WorkInfo? = null) {
    val working get() = work?.state?.isFinished == false
    val error get() = work?.takeIf { it.state == WorkInfo.State.FAILED }
        ?.outputData?.getString(OfflineDownloads.ERROR)
}

class LibraryViewModel(application: Application) : AndroidViewModel(application) {
    private val graph = application.graph
    private val dao = graph.library.dao
    private val sourceTracks = dao.tracks()
    private val diskRevision = MutableStateFlow(0)
    val settings = graph.settings.values
    val busy = MutableStateFlow(false)
    val message = MutableStateFlow<String?>(null)
    val localImport = MutableStateFlow<LocalImportProgress?>(null)
    val driveImport = MutableStateFlow<DriveImportFeedback?>(null)
    private var authorizingAccount: String? = null

    val library = combine(sourceTracks, dao.favourites(), dao.playlists(), dao.playlistTracks(), dao.history()) {
            tracks, favourites, playlists, memberships, history ->
        LibraryState(tracks, favourites.toSet(), playlists, memberships, history)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryState())

    val downloads = combine(sourceTracks, graph.downloads.jobs, diskRevision) { tracks, jobs, _ ->
        withContext(Dispatchers.IO) {
            val byTag = jobs.flatMap { job -> job.tags.map { it to job } }.groupBy({ it.first }, { it.second })
            tracks.filter { it.driveAccount != null }.associate { track ->
                val matching = byTag[OfflineDownloads.workName(track.id)].orEmpty()
                val job = matching.firstOrNull { !it.state.isFinished } ?: matching.firstOrNull()
                track.id to DownloadStatus(graph.downloads.file(track.id).isFile, job)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    init {
        run("Could not restore your music library") { graph.library.migrateLocalLibrary() }
    }

    fun import(uris: List<Uri>) {
        val selected = uris.distinct()
        if (selected.isEmpty() || localImport.value?.running == true) return
        var progress = LocalImportProgress(selected.size)
        localImport.value = progress
        run("Could not import music") {
            try {
                for (uri in selected) {
                    val item = graph.library.import(uri)
                    progress = when {
                        item.failure != null -> progress.copy(failures = progress.failures + item.failure)
                        item.alreadyAdded -> progress.copy(alreadyAdded = progress.alreadyAdded + 1)
                        else -> progress.copy(added = progress.added + 1)
                    }
                    localImport.value = progress
                }
                progress = progress.copy(running = false)
            } catch (failure: Exception) {
                progress = progress.copy(running = false, stopped = true)
                throw failure
            } finally {
                localImport.value = progress
            }
        }
    }

    suspend fun songDetails(track: Track, downloaded: Boolean): AudioDetails {
        val fallback = AudioDetails(sizeBytes = track.size, fileName = track.title.takeIf { track.driveFileId != null })
        val uri = when {
            track.driveFileId == null -> Uri.parse(track.uri)
            downloaded -> Uri.fromFile(graph.downloads.file(track.id))
            else -> return fallback
        }
        val details = try {
            graph.library.audioDetails(uri)
        } catch (failure: CancellationException) {
            throw failure
        } catch (_: RuntimeException) {
            return fallback
        }
        return details.copy(fileName = details.fileName ?: fallback.fileName,
            sizeBytes = details.sizeBytes ?: fallback.sizeBytes)
    }

    fun favourite(id: String, enabled: Boolean) = run("Could not update favourites") {
        if (enabled) dao.addFavourite(Favourite(id)) else dao.removeFavourite(id)
    }

    fun savePlaylist(playlist: Playlist?, name: String) = run("Could not save the playlist") {
        try {
            if (playlist == null) dao.createPlaylist(Playlist(name = name.trim()))
            else dao.renamePlaylist(playlist.id, name.trim())
        } catch (_: SQLiteConstraintException) {
            message.value = "A playlist with that name already exists."
        }
    }

    fun deletePlaylist(id: Long) = run("Could not delete the playlist") { dao.deletePlaylist(id) }

    fun addToPlaylist(id: Long, trackId: String) = run("Could not update the playlist") {
        dao.addPlaylistTrack(id, trackId)
    }

    fun removeFromPlaylist(id: Long, trackId: String) = run("Could not update the playlist") {
        dao.removePlaylistTrack(id, trackId)
    }

    fun clearHistory() = run("Could not clear listening history") { dao.clearHistory() }

    fun appearance(theme: AppTheme, label: String) = graph.settings.appearance(theme, label)

    fun beginAuthorization(email: String, resolve: (android.app.PendingIntent) -> Unit) {
        if (busy.value) return
        authorizingAccount = email
        busy.value = true
        driveImport.value = null
        run("Could not connect to Google Drive", drive = true) {
            try {
                val result = graph.authorization.authorize(email)
                val consent = result.pendingIntent
                if (result.hasResolution() && consent != null) {
                    resolve(consent)
                } else {
                    graph.authorization.requireToken(result)
                    connect(email)
                    finishAuthorization()
                }
            } catch (failure: Exception) {
                finishAuthorization()
                throw failure
            }
        }
    }

    fun finishAuthorization(data: Intent?, accepted: Boolean) {
        val email = authorizingAccount ?: return
        run("Could not connect to Google Drive", drive = true) {
            try {
                if (accepted) {
                    graph.authorization.finish(data)
                    connect(email)
                } else {
                    driveImport.value = DriveImportFeedback("Google Drive connection was cancelled.")
                }
            } finally {
                finishAuthorization()
            }
        }
    }

    private fun finishAuthorization() {
        authorizingAccount = null
        busy.value = false
    }

    private suspend fun connect(email: String) {
        graph.settings.selectAccount(email)
        val folders = settings.value.folders
        if (folders.isNotEmpty()) refresh(email, folders)
        else driveImport.value = DriveImportFeedback("Google Drive connected. Add a music folder to browse your tracks.")
    }

    fun disconnect() {
        if (!busy.value) {
            graph.settings.selectAccount(null)
            driveImport.value = null
        }
    }

    fun saveFolders(input: String) {
        val account = settings.value.account ?: return
        driveAction("Could not load Drive folders") {
            val folders = parseFolders(input)
            if (refresh(account, folders)) graph.settings.selectFolders(account, folders)
        }
    }

    fun refreshDrive() {
        val current = settings.value
        val account = current.account ?: return
        driveAction("Could not refresh Google Drive") { refresh(account, current.folders) }
    }

    private suspend fun refresh(account: String, folders: Set<String>): Boolean {
        val scan = graph.drive.scan(account, folders)
        if (scan.catalogueComplete) graph.library.replaceDriveLibrary(account, scan.tracks)
        else if (scan.tracks.isNotEmpty()) dao.saveTracks(scan.tracks)

        val count = scan.tracks.size
        val summary = when {
            folders.isEmpty() -> "No Drive folders selected."
            count == 0 && scan.issues.isNotEmpty() -> "No Drive songs could be added."
            count == 0 -> "No audio files found in the selected Drive folders."
            scan.issues.isNotEmpty() -> "$count Drive ${if (count == 1) "song loaded" else "songs loaded"}. Some items could not be added."
            else -> "$count Drive ${if (count == 1) "song loaded" else "songs loaded"}."
        }
        val feedback = if (scan.catalogueComplete) summary else "$summary Your previous Drive library was kept."
        driveImport.value = DriveImportFeedback(feedback, scan.issues)
        return scan.catalogueComplete || scan.foldersRead > 0
    }

    fun download(track: Track) = run("Could not schedule the download") { graph.downloads.download(track) }

    fun removeDownload(id: String) = run("Could not remove the download") {
        check(withContext(Dispatchers.IO) { graph.downloads.remove(id) })
        diskRevision.value++
    }

    private fun driveAction(context: String, action: suspend () -> Unit) {
        if (busy.value) return
        busy.value = true
        driveImport.value = null
        run(context, drive = true) {
            try {
                action()
            } finally {
                busy.value = false
            }
        }
    }

    private fun run(context: String, drive: Boolean = false, action: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                val detail = when ((failure as? DriveHttpFailure)?.status) {
                    401, 403 -> "Check the selected Google account and reconnect it in Settings."
                    429 -> "Drive is limiting requests. Try again shortly."
                    else -> failure.message?.takeIf { it.length <= 160 }
                }
                if (drive) {
                    driveImport.value = DriveImportFeedback(context, listOf(detail ?: "Try refreshing Drive."))
                } else {
                    message.value = if (detail == null) context else "$context. $detail"
                }
            }
        }
    }
}
