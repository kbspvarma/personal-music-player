package com.personalmusic.player.drive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveFoldersTest {
    @Test
    fun normalizesFolderLinksAndIds() {
        assertEquals(
            setOf("Folder_123", "Other-456"),
            parseFolders(" Folder_123\n\nhttps://drive.google.com/drive/u/2/folders/Other-456/?usp=sharing\nOther-456"),
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsLinksFromAnotherHost() {
        parseFolders("https://drive.google.com.example/drive/folders/Folder_123")
    }

    @Test
    fun acceptsAnEmptySelectionAndRecognizesBinaryAudio() {
        assertTrue(parseFolders("  \n").isEmpty())
        assertTrue(isAudio("audio/mpeg", "Unnamed"))
        assertTrue(isAudio("application/octet-stream", "Track.FLAC"))
        assertFalse(isAudio("application/vnd.google-apps.document", "Track.mp3"))
    }
}
