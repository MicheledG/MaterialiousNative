package it.micheledg.materialious.player.ui

import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import it.micheledg.materialious.player.Phase
import it.micheledg.materialious.player.PlayerUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The minimised player bar, playing and paused. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h120dp-xxhdpi")
class MiniPlayerShotsTest {
    @get:Rule val rule = createComposeRule()
    private val state = PlayerUiState(videoId = "v", phase = Phase.READY, title = "A video with a title long enough to run past the end", author = "A channel", durationMs = 600_000)

    private fun shoot(name: String, playing: Boolean) {
        rule.setContent { MaterialTheme { Box(Modifier.background(Color.Black)) { MiniPlayerBar(TestPlayer(playing = playing), state, {}, {}) } } }
        shadowOf(Looper.getMainLooper()).idle()
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("shots/$name.png")
    }

    @Test fun playing() = shoot("mini-playing", true)

    @Test fun paused() = shoot("mini-paused", false)
}
