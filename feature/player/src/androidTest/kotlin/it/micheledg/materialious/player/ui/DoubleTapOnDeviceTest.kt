package it.micheledg.materialious.player.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import it.micheledg.materialious.player.Phase
import it.micheledg.materialious.player.PlayerUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A double tap on a real device: the right half jumps forward 10 seconds, the left half back, with the seconds shown. */
@RunWith(AndroidJUnit4::class)
class DoubleTapOnDeviceTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun doubleTapJumpsOnEachSide() {
        val player = TestPlayer(positionMs = 100_000, playing = false)
        rule.setContent {
            MaterialTheme {
                PlayerContent(
                    player, PlayerUiState(videoId = "v", phase = Phase.READY, title = "t", durationMs = 600_000), null, PlayerActions(),
                    modifier = Modifier.fillMaxSize(), controlsInitiallyVisible = false,
                )
            }
        }
        rule.onNodeWithContentDescription("Video player").performTouchInput { doubleClick(Offset(width * 0.8f, height * 0.5f)) }
        rule.waitUntil(3_000) { player.positionMs == 110_000L }
        rule.onNodeWithText("10 seconds").assertExists()
        rule.onNodeWithContentDescription("Video player").performTouchInput { doubleClick(Offset(width * 0.2f, height * 0.5f)) }
        rule.waitUntil(3_000) { player.positionMs == 100_000L }
        assertEquals(100_000L, player.positionMs)
    }
}
