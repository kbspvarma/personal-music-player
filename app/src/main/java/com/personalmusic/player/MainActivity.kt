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
import androidx.media3.common.Player
import kotlinx.coroutines.delay
import org.json.JSONObject
import org.json.JSONArray
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi

@OptIn(ExperimentalLayoutApi::class)
class MainActivity : ComponentActivity() {
    private var controller by mutableStateOf<MediaController?>(null)
    private val prefs by lazy { getSharedPreferences("library", MODE_PRIVATE) }
    private val future by lazy { MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java))).buildAsync() }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        future.addListener({ if (!isDestroyed) controller = runCatching { future.get() }.getOrNull() }, ContextCompat.getMainExecutor(this))
        setContent {
            var theme by remember { mutableStateOf(prefs.getString("theme", "System") ?: "System") }
            MaterialTheme(colorScheme = if (theme == "Dark" || (theme == "System" && isSystemInDarkTheme())) darkColorScheme() else lightColorScheme()) {
                var library by remember { mutableStateOf(prefs.getStringSet("uris", emptySet()).orEmpty().toList()) }
                var favourites by remember { mutableStateOf(prefs.getStringSet("favourites", emptySet()).orEmpty().toSet()) }
                var query by remember { mutableStateOf("") }
                var onlyFavourites by remember { mutableStateOf(false) }
                var playlists by remember { mutableStateOf(readPlaylists()) }
                var selected by remember { mutableStateOf<String?>(null) }
                var editing by remember { mutableStateOf(false) }
                var name by remember { mutableStateOf("") }
                var adding by remember { mutableStateOf<String?>(null) }
                var current by remember { mutableStateOf("") }
                var position by remember { mutableLongStateOf(0L) }
                var duration by remember { mutableLongStateOf(0L) }
                var playing by remember { mutableStateOf(false) }
                var shuffle by remember { mutableStateOf(false) }
                var repeat by remember { mutableIntStateOf(Player.REPEAT_MODE_OFF) }
                LaunchedEffect(controller) {
                    while (true) {
                        controller?.let {
                            current = it.mediaMetadata.title?.toString().orEmpty()
                            position = it.currentPosition.coerceAtLeast(0L)
                            duration = it.duration.coerceAtLeast(0L)
                            playing = it.isPlaying
                            shuffle = it.shuffleModeEnabled
                            repeat = it.repeatMode
                        }
                        delay(500)
                    }
                }
                fun save(updated: Map<String, List<String>>) {
                    playlists = updated
                    val json = JSONObject()
                    updated.forEach { (key, values) -> json.put(key, JSONArray(values)) }
                    prefs.edit().putString("playlists", json.toString()).apply()
                }
                val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
                    val retained = uris.filter { uri -> runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }.isSuccess }
                    library = (library + retained.map { it.toString() }).distinct()
                    prefs.edit().putStringSet("uris", library.toSet()).apply()
                }
                val tracks = library.map { Track(it, titleFor(Uri.parse(it)), it, "local") }.filter { it.title.contains(query, true) && (!onlyFavourites || it.id in favourites) && (selected == null || it.id in playlists[selected].orEmpty()) }
                Column(Modifier.fillMaxSize().padding(16.dp)) {
                    Text(getString(R.string.app_name), style = MaterialTheme.typography.headlineLarge)
                    Button(onClick = { picker.launch(arrayOf("audio/*")) }) { Text("Add local music") }
                    OutlinedTextField(query, { query = it }, label = { Text("Search music") }, modifier = Modifier.fillMaxWidth())
                    FilterChip(selected = onlyFavourites, onClick = { onlyFavourites = !onlyFavourites }, label = { Text("Favourites") })
                    FlowRow {
                        TextButton(onClick = { selected = null }) { Text("All songs") }
                        TextButton(onClick = { name = ""; editing = true }) { Text("New playlist") }
                        TextButton(onClick = {
                            theme = when (theme) { "System" -> "Light"; "Light" -> "Dark"; else -> "System" }
                            prefs.edit().putString("theme", theme).apply()
                        }) { Text("Theme: $theme") }
                    }
                    FlowRow {
                        playlists.keys.forEach { key ->
                            FilterChip(selected = selected == key, onClick = { selected = key }, label = { Text(key) })
                        }
                    }
                    selected?.let { key ->
                        Row {
                            TextButton(onClick = { save(playlists - key); selected = null }) { Text("Delete playlist") }
                        }
                    }
                    if (editing) AlertDialog(
                        onDismissRequest = { editing = false },
                        title = { Text("Create playlist") },
                        text = { OutlinedTextField(name, { name = it }, label = { Text("Name") }) },
                        confirmButton = { TextButton(enabled = name.isNotBlank() && name.trim() !in playlists, onClick = {
                            save(playlists + (name.trim() to emptyList<String>())); editing = false
                        }) { Text("Create") } },
                        dismissButton = { TextButton(onClick = { editing = false }) { Text("Cancel") } }
                    )
                    adding?.let { id ->
                        AlertDialog(onDismissRequest = { adding = null }, title = { Text("Add to playlist") },
                            text = { Column { playlists.keys.forEach { key ->
                                TextButton(onClick = { save(playlists + (key to (playlists[key].orEmpty() + id).distinct())); adding = null }) { Text(key) }
                            }; if (playlists.isEmpty()) Text("Create a playlist first") } },
                            confirmButton = { TextButton(onClick = { adding = null }) { Text("Close") } })
                    }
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
                                TextButton(onClick = { adding = track.id }) { Text("+") }
                                selected?.let { key ->
                                    TextButton(onClick = { save(playlists + (key to playlists[key].orEmpty().filterNot { it == track.id })) }) { Text("−") }
                                }
                                TextButton(onClick = {
                                    favourites = if (track.id in favourites) favourites - track.id else favourites + track.id
                                    prefs.edit().putStringSet("favourites", favourites).apply()
                                }) { Text(if (track.id in favourites) "♥" else "♡") }
                            }
                        }
                    }
                    Text(current.ifEmpty { "Select a song" })
                    Slider(value = if (duration > 0) (position.toDouble() / duration).toFloat().coerceIn(0f, 1f) else 0f,
                        onValueChange = { fraction -> if (duration > 0) controller?.seekTo((fraction * duration).toLong()) },
                        enabled = duration > 0)
                    Text("${position / 60000}:${(position / 1000 % 60).toString().padStart(2, '0')} / ${duration / 60000}:${(duration / 1000 % 60).toString().padStart(2, '0')}")
                    Row {
                        TextButton(onClick = { controller?.seekToPreviousMediaItem() }) { Text("Previous") }
                        TextButton(onClick = { controller?.let { if (it.isPlaying) it.pause() else it.play() } }) { Text(if (playing) "Pause" else "Play") }
                        TextButton(onClick = { controller?.seekToNextMediaItem() }) { Text("Next") }
                    }
                    Row {
                        TextButton(onClick = { controller?.shuffleModeEnabled = !shuffle }) { Text(if (shuffle) "Shuffle on" else "Shuffle off") }
                        TextButton(onClick = { controller?.repeatMode = (repeat + 1) % 3 }) { Text(listOf("Repeat off", "Repeat one", "Repeat all")[repeat.coerceIn(0, 2)]) }
                    }
                    Text("Google Drive: integration planned")
                }
            }
        }
    }
    private fun readPlaylists(): Map<String, List<String>> = runCatching {
        val json = JSONObject(prefs.getString("playlists", "{}") ?: "{}")
        json.keys().asSequence().associateWith { key ->
            val array = json.getJSONArray(key)
            (0 until array.length()).map { array.getString(it) }
        }
    }.getOrDefault(emptyMap())
    private fun titleFor(uri: Uri): String = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment ?: "Unknown track"
    override fun onDestroy() {
        MediaController.releaseFuture(future)
        super.onDestroy()
    }
}
