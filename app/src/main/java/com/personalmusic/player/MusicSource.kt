package com.personalmusic.player

data class Track(val id: String, val title: String, val uri: String, val source: String)
data class DriveSelection(val accountId: String, val folderIds: Set<String>)
interface MusicSource {
    suspend fun tracks(): List<Track>
}
// Future Drive implementation must resolve fresh authorized playback URLs.
// Account and folder selection are runtime settings, never embedded credentials.
