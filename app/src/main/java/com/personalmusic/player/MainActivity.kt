package com.personalmusic.player

import android.os.Bundle
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.core.content.ContextCompat
import android.provider.OpenableColumns

class MainActivity : ComponentActivity() {
    private var controller by mutableStateOf<MediaController?>(null)
    private val prefs by lazy { getSharedPreferences("library", MODE_PRIVATE) }
    private val future by lazy { MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java))).buildAsync() }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        future.addListener({ if (!isDestroyed) controller = runCatching { future.get() }.getOrNull() }, ContextCompat.getMainExecutor(this))
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                var library by remember { mutableStateOf(prefs.getStringSet("uris", emptySet()).orEmpty().toList()) }
                var favourites by remember { mutableStateOf(prefs.getStringSet("favourites", emptySet()).orEmpty().toSet()) }
                var query by remember { mutableStateOf("") }
                var onlyFavourites by remember { mutableStateOf(false) }
                var current by remember { mutableStateOf("") }
                val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
                    val retained = uris.filter { uri -> runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }.isSuccess }
                    library = (library + retained.map { it.toString() }).distinct()
                    prefs.edit().putStringSet("uris", library.toSet()).apply()
                }
                val tracks = library.map { Track(it, titleFor(Uri.parse(it)), it, "local") }.filter { it.title.contains(query, true) && (!onlyFavourites || it.id in favourites) }
                Column(Modifier.fillMaxSize().padding(16.dp)) {
                    Text(getString(R.string.app_name), style = MaterialTheme.typography.headlineLarge)
                    Button(onClick = { picker.launch(arrayOf("audio/*")) }) { Text("Add local music") }
                    OutlinedTextField(query, { query = it }, label = { Text("Search music") }, modifier = Modifier.fillMaxWidth())
                    FilterChip(selected = onlyFavourites, onClick = { onlyFavourites = !onlyFavourites }, label = { Text("Favourites") })
                    LazyColumn(Modifier.weight(1f)) {
                        items(tracks, key = { it.id }) { track ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                TextButton(enabled = controller != null, onClick = {
                                    controller?.apply {
                                        setMediaItems(tracks.map { MediaItem.Builder().setMediaId(it.id).setUri(it.uri).setMediaMetadata(MediaMetadata.Builder().setTitle(it.title).build()).build() }, tracks.indexOf(track), 0L)
                                        prepare(); play()
                                    }
                                    current = track.title
                                }, modifier = Modifier.weight(1f)) { Text(track.title) }
                                TextButton(onClick = {
                                    favourites = if (track.id in favourites) favourites - track.id else favourites + track.id
                                    prefs.edit().putStringSet("favourites", favourites).apply()
                                }) { Text(if (track.id in favourites) "♥" else "♡") }
                            }
                        }
                    }
                    Text(current.ifEmpty { "Select a song" })
                    Row {
                        TextButton(onClick = { controller?.seekToPreviousMediaItem() }) { Text("Previous") }
                        TextButton(onClick = { controller?.let { if (it.isPlaying) it.pause() else it.play() } }) { Text("Play / Pause") }
                        TextButton(onClick = { controller?.seekToNextMediaItem() }) { Text("Next") }
                    }
                    Text("Google Drive: integration planned")
                }
            }
        }
    }
    private fun titleFor(uri: Uri): String = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment ?: "Unknown track"
    override fun onDestroy() {
        MediaController.releaseFuture(future)
        super.onDestroy()
    }
}
