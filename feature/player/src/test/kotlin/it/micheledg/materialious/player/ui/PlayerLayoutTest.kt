package it.micheledg.materialious.player.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import it.micheledg.materialious.player.Phase
import it.micheledg.materialious.player.PlayerUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h800dp-xxhdpi")
class PlayerLayoutTest {
    @get:Rule val rule = createComposeRule()

    private val state = PlayerUiState(videoId = "v", phase = Phase.READY, title = "A video", durationMs = 600_000)

    private fun layout(fullscreen: Boolean, pip: Boolean = false, onFullscreen: () -> Unit = {}) = rule.setContent {
        PlayerLayout(fullscreen, pip, Modifier.fillMaxSize(), below = { Text("Watch details") }) { m ->
            PlayerContent(TestPlayer(playing = false), state, null, PlayerActions(onFullscreen = onFullscreen), modifier = m, fullscreen = fullscreen)
        }
    }

    @Test
    fun `in portrait the video is 16 by 9 and the details sit under it`() {
        layout(fullscreen = false)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val bounds = rule.onNodeWithContentDescription("Video player").getUnclippedBoundsInRoot()
        assertEquals(16f / 9f, bounds.width.value / bounds.height.value, 0.02f)
        rule.onNodeWithText("Watch details").assertExists()
        assertEquals(true, rule.onNodeWithText("Watch details").getUnclippedBoundsInRoot().top >= bounds.bottom)
    }

    @Test
    fun `in full screen the video fills the window and the details are gone`() {
        layout(fullscreen = true)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        rule.onNodeWithContentDescription("Video player").assertHeightIsEqualTo(800.dp)
        rule.onNodeWithText("Watch details").assertDoesNotExist()
    }

    @Test
    fun `picture in picture also hides the details`() {
        layout(fullscreen = false, pip = true)
        rule.onNodeWithText("Watch details").assertDoesNotExist()
    }

    @Test
    fun `the full screen button asks the host`() {
        var asked = 0
        layout(fullscreen = false, onFullscreen = { asked++ })
        shadowOf(android.os.Looper.getMainLooper()).idle()
        rule.onNodeWithContentDescription("Full screen").performClick()
        assertEquals(1, asked)
    }
}
