package it.micheledg.materialious.player.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import it.micheledg.materialious.player.Phase
import it.micheledg.materialious.player.PlayerUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h800dp-xxhdpi")
class MiniPlayerTest {
    @get:Rule val rule = createComposeRule()
    private val state = PlayerUiState(videoId = "v", phase = Phase.READY, title = "A video", author = "A channel", durationMs = 600_000)

    private fun show(player: TestPlayer, expand: () -> Unit = {}, close: () -> Unit = {}) {
        rule.setContent { MaterialTheme { MiniPlayerBar(player, state, expand, close) } }
        shadowOf(android.os.Looper.getMainLooper()).idle()
        rule.waitForIdle()
    }

    @Test
    fun `it shows the title and channel and pauses on the button without expanding`() {
        val player = TestPlayer(playing = true)
        var expanded = 0
        show(player, expand = { expanded++ })
        rule.onNodeWithText("A video").assertIsDisplayed()
        rule.onNodeWithText("A channel").assertIsDisplayed()
        rule.onNodeWithContentDescription("Pause").performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertFalse(player.playing)
        assertEquals(0, expanded)
    }

    @Test
    fun `a tap on the bar expands it`() {
        var expanded = 0
        show(TestPlayer(), expand = { expanded++ })
        rule.onNodeWithText("A video").performClick()
        assertEquals(1, expanded)
    }

    @Test
    fun `close and a sideways swipe stop it`() {
        var closed = 0
        show(TestPlayer(), close = { closed++ })
        rule.onNodeWithContentDescription("Close").performClick()
        assertEquals(1, closed)
    }

    @Test
    fun `swiping the bar sideways closes it`() {
        var closed = 0
        show(TestPlayer(), close = { closed++ })
        rule.onNodeWithText("A video").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        assertEquals(1, closed)
    }
}
