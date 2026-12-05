package com.personalmusic.player.drive

private val fileIdPattern = Regex("[A-Za-z0-9_-]+")
private val folderLinkPattern = Regex(
    """https://drive\.google\.com/drive/(?:u/\d+/)?folders/([A-Za-z0-9_-]+)/?(?:[?#][^\s]*)?"""
)
private val audioExtensions = setOf("aac", "aif", "aiff", "alac", "amr", "flac", "m4a", "mp3",
    "mp4", "oga", "ogg", "opus", "wav", "wma")

fun parseFolders(input: String): Set<String> = input.lineSequence()
    .map(String::trim)
    .filter(String::isNotEmpty)
    .map { entry ->
        folderLinkPattern.matchEntire(entry)?.groupValues?.get(1)
            ?: entry.takeIf(fileIdPattern::matches)
            ?: throw IllegalArgumentException("Enter a Google Drive folder link or ID on each line.")
    }
    .toCollection(linkedSetOf())

internal fun isAudio(mime: String, name: String): Boolean =
    mime.startsWith("audio/") ||
        (mime == "application/octet-stream" && name.substringAfterLast('.', "").lowercase() in audioExtensions)
