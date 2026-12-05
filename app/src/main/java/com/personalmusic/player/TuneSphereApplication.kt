package com.personalmusic.player

import android.app.Application
import android.content.Context
import androidx.room.Room
import com.personalmusic.player.drive.DriveAuthorization
import com.personalmusic.player.drive.DriveMusicSource
import com.personalmusic.player.drive.OfflineDownloads
import com.personalmusic.player.library.LibraryDatabase
import com.personalmusic.player.library.LibraryRepository
import com.personalmusic.player.library.LocalMusicSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient

class TuneSphereApplication : Application() {
    val graph by lazy { AppGraph(this) }
}

val Context.graph: AppGraph
    get() = (applicationContext as TuneSphereApplication).graph

enum class AppTheme { System, Light, Dark }

data class Settings(
    val theme: AppTheme,
    val label: String,
    val account: String?,
    val folders: Set<String>,
)

class AppSettings(context: Context) {
    private val defaults = context.getString(R.string.app_name)
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val legacy = context.getSharedPreferences("library", Context.MODE_PRIVATE)
    private val current = MutableStateFlow(read())
    val values = current.asStateFlow()

    fun appearance(theme: AppTheme, label: String) {
        prefs.edit().putString("theme", theme.name).putString("label", label.trim()).apply()
        current.value = read()
    }

    fun selectAccount(account: String?) {
        prefs.edit().putString("account", account).apply()
        current.value = read()
    }

    fun selectFolders(account: String, folders: Set<String>) {
        prefs.edit().putString("folders:$account", folders.joinToString("\n")).apply()
        current.value = read()
    }

    private fun read(): Settings {
        val theme = prefs.getString("theme", null) ?: legacy.getString("theme", null)
        val account = prefs.getString("account", null)
        val folders = account?.let { prefs.getString("folders:$it", null) }
        return Settings(
            AppTheme.entries.firstOrNull { it.name == theme } ?: AppTheme.System,
            prefs.getString("label", null)?.ifBlank { defaults } ?: defaults,
            account,
            folders.orEmpty().lineSequence().filter(String::isNotBlank).toSet(),
        )
    }
}

class AppGraph(context: Context) {
    private val db = Room.databaseBuilder(context, LibraryDatabase::class.java, "tunesphere.db").build()
    val settings = AppSettings(context)
    val library = LibraryRepository(db, LocalMusicSource(context),
        context.getSharedPreferences("library", Context.MODE_PRIVATE))
    val authorization by lazy { DriveAuthorization(context) }
    val http = OkHttpClient.Builder()
        .followRedirects(false)
        .build()
    val drive by lazy { DriveMusicSource(authorization, http) }
    val downloads = OfflineDownloads(context)
}
