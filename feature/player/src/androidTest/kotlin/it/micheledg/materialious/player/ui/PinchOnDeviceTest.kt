package it.micheledg.materialious.player.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import it.micheledg.materialious.player.Phase
import it.micheledg.materialious.player.PlayerUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The two-finger gesture on a real device: pinch out in full screen fills the frame, pinch in is original again. */
@RunWith(AndroidJUnit4::class)
class PinchOnDeviceTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun pinchOutFillsAndPinchInRestores() {
        val player = TestPlayer(videoWidth = 1280, videoHeight = 720, playing = false)
        rule.setContent {
            MaterialTheme {
                PlayerContent(
                    player, PlayerUiState(videoId = "v", phase = Phase.READY, title = "t", durationMs = 600_000), null, PlayerActions(),
                    modifier = Modifier.fillMaxSize(), fullscreen = true, controlsInitiallyVisible = false,
                )
            }
        }
        rule.onNodeWithContentDescription("Video player").performTouchInput {
            pinch(Offset(width * 0.45f, height / 2f), Offset(width * 0.40f, height / 2f), Offset(width * 0.55f, height / 2f), Offset(width * 0.60f, height / 2f))
        }
        rule.onNodeWithText("Zoomed to fill").assertExists()
        rule.waitUntil(3_000) { rule.onAllNodesWithTextCount("Zoomed to fill") == 0 }
        rule.onNodeWithContentDescription("Video player").performTouchInput {
            pinch(Offset(width * 0.40f, height / 2f), Offset(width * 0.45f, height / 2f), Offset(width * 0.60f, height / 2f), Offset(width * 0.55f, height / 2f))
        }
        rule.onNodeWithText("Original").assertExists()
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTextCount(text: String) =
        onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().size
}
