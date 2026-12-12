package it.micheledg.materialious.player.ui

import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import it.micheledg.materialious.player.Phase
import it.micheledg.materialious.player.PlayerUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The settled bar always names the video: from the player, or from the page when the player has no title yet. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h800dp-xxhdpi")
class MiniPlayerNamesTest {
    @get:Rule val rule = createComposeRule()
    private val ready = PlayerUiState(videoId = "v", phase = Phase.READY, durationMs = 600_000)

    @Test fun `the page's title and channel stand in for a player that has none`() {
        val s = named(ready, "Page title", "Page channel")
        assertEquals("Page title", s.title)
        assertEquals("Page channel", s.author)
        val own = named(ready.copy(title = "Own title", author = "Own channel"), "Page title", "Page channel")
        assertEquals("Own title", own.title)
        assertEquals("Own channel", own.author)
        assertEquals("Page title", named(ready.copy(title = " "), "Page title", null).title)
    }

    private fun contrast(a: Color, b: Color): Double {
        val l1 = a.luminance().toDouble(); val l2 = b.luminance().toDouble()
        return (maxOf(l1, l2) + 0.05) / (minOf(l1, l2) + 0.05)
    }

    @Composable
    private fun Settled(state: PlayerUiState) {
        val sheet = rememberPlayerSheetState(PlayerPosition.Minimized)
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val w = with(LocalDensity.current) { maxWidth.toPx() }
            val h = with(LocalDensity.current) { maxHeight.toPx() }
            PlayerSheet(sheet, SheetDock(0f, w, h), 16f / 9, false, {}, miniBar = { MiniPlayerBar(TestPlayer(), state, {}) }, below = {}) { Box(Modifier.fillMaxSize()) }
        }
    }

    private fun settled(dark: Boolean, state: PlayerUiState, shot: String) {
        val scheme = if (dark) darkColorScheme() else lightColorScheme()
        rule.setContent { MaterialTheme(colorScheme = scheme) { Settled(state) } }
        shadowOf(Looper.getMainLooper()).idle()
        rule.waitForIdle()
        rule.onNodeWithText("Page title").assertIsDisplayed()
        rule.onNodeWithText("Page channel").assertIsDisplayed()
        assertTrue(contrast(scheme.onSurface, scheme.surfaceContainerHigh) >= 4.5)
        rule.onRoot().captureRoboImage("shots/$shot.png")
    }

    @Test fun `the settled bar shows title and channel when the player has none, light`() = settled(false, named(ready, "Page title", "Page channel"), "mini-named-light")

    @Test fun `the settled bar shows title and channel when the player has none, dark`() = settled(true, named(ready, "Page title", "Page channel"), "mini-named-dark")

    @Test fun `pip is for a playing video when the setting is on`() {
        assertTrue(pipOnLeave(playing = true, setting = true))
        assertEquals(false, pipOnLeave(playing = false, setting = true))
        assertEquals(false, pipOnLeave(playing = true, setting = false))
    }
}
