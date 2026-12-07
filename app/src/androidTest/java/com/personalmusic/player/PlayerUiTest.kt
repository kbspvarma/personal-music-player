package com.personalmusic.player

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.personalmusic.player.ui.NowPlayingDialog
import com.personalmusic.player.ui.PlaybackState
import com.personalmusic.player.ui.QueueEditor
import com.personalmusic.player.ui.QueueSong
import com.personalmusic.player.ui.rememberSongArtwork
import com.personalmusic.player.ui.nextRepeatMode
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class PlayerUiTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun displaysArtworkAndDistinguishesEveryRepeatMode() {
        val cover = ByteArrayOutputStream().use { bytes ->
            val bitmap = Bitmap.createBitmap(12, 12, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.MAGENTA)
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, bytes)
            bitmap.recycle()
            bytes.toByteArray()
        }
        var mode by mutableStateOf(Player.REPEAT_MODE_OFF)
        compose.setContent {
            MaterialTheme {
                val artwork = rememberSongArtwork(cover)
                NowPlayingDialog(
                    state = PlaybackState(hasMedia = true, title = "Test track", artist = "Test artist",
                        album = "Test album", repeat = mode),
                    controller = null, artwork = artwork, showInfo = null, showQueue = {}, close = {},
                )
            }
        }
        compose.onNodeWithText("Test artist").assertIsDisplayed()
        compose.onNodeWithText("Test album").assertIsDisplayed()
        compose.waitUntil(5_000) {
            compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Album artwork"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("Album artwork").assertIsDisplayed()
        for (label in listOf("Repeat off", "Repeat one", "Repeat all", "Repeat off")) {
            compose.onNodeWithText(label).assertIsDisplayed()
            compose.runOnIdle { mode = nextRepeatMode(mode) }
        }
    }

    @Test
    fun queueMovesDirectlyToTopAndAcceptsTouchReordering() {
        val songs = listOf("First", "Second", "Third").map { QueueSong(it, it, "") }
        var movement by mutableStateOf<Pair<Int, Int>?>(null)
        compose.setContent {
            MaterialTheme {
                Box(Modifier.size(320.dp, 320.dp)) {
                    QueueEditor(songs, 0, true, play = {}, move = { from, to -> movement = from to to }, remove = {})
                }
            }
        }
        compose.onNodeWithContentDescription("Queue options for Third").performClick()
        compose.onNodeWithText("Move to top").performClick()
        compose.runOnIdle { assertEquals(2 to 0, movement) }
        val first = compose.onNodeWithContentDescription("Drag First")
        val dy = compose.onNodeWithContentDescription("Drag Third").fetchSemanticsNode().boundsInRoot.center.y -
            first.fetchSemanticsNode().boundsInRoot.center.y
        first.performTouchInput {
            down(center)
            moveBy(Offset(0f, dy / 2))
            moveBy(Offset(0f, dy / 2))
            up()
        }
        compose.runOnIdle { assertEquals(0 to 2, movement) }
    }
}
