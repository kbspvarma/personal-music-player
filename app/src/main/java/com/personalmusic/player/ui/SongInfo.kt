package com.personalmusic.player.ui

import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.personalmusic.player.library.AudioDetails
import com.personalmusic.player.library.Track

@Composable
fun SongInfoDialog(
    track: Track,
    download: DownloadStatus,
    playbackDuration: Long?,
    load: suspend (Track, Boolean) -> AudioDetails,
    close: () -> Unit,
) {
    var details by remember(track, download.saved) { mutableStateOf<AudioDetails?>(null) }
    LaunchedEffect(track, download.saved) {
        details = load(track, download.saved)
    }
    val artwork = rememberSongArtwork(details?.artwork)
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Song info") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (artwork != null) SongArtwork(artwork, Modifier.size(132.dp), "Album artwork")
                InfoField("Title", details?.title ?: track.title)
                (details?.artist ?: track.artist).takeIf(String::isNotBlank)?.let { InfoField("Artist", it) }
                details?.album?.takeIf(String::isNotBlank)?.let { InfoField("Album", it) }
                val duration = details?.durationMs ?: playbackDuration
                duration?.takeIf { it > 0 }?.let { InfoField("Duration", DateUtils.formatElapsedTime(it / 1000L)) }
                details?.fileName?.takeIf { it != track.title && it != details?.title }?.let { InfoField("File name", it) }
                (details?.sizeBytes ?: track.size)?.takeIf { it >= 0 }?.let {
                    InfoField("File size", Formatter.formatFileSize(context, it))
                }
                val source = when {
                    track.driveAccount == null -> "Original file selected through Android"
                    download.saved -> "Google Drive · offline copy saved on this phone"
                    else -> "Google Drive · streams over Wi-Fi or mobile data"
                }
                InfoField("Source", source)
                if (track.driveAccount == null) {
                    Text("TuneSphere reads this file where it is stored. Files from cloud providers may need an internet connection.",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { IconLabel(Icons.Filled.Check, "Done") } },
    )
}

@Composable
private fun InfoField(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value)
    }
}
