package it.micheledg.materialious.player.ui

import android.os.Looper
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import it.micheledg.materialious.player.CaptionStyle
import it.micheledg.materialious.player.Phase
import it.micheledg.materialious.player.PlayerUiState
import it.micheledg.materialious.player.captions.CaptionEvent
import it.micheledg.materialious.player.captions.CaptionSegment
import it.micheledg.materialious.player.captions.CaptionTimeline
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders of automatic captions in the real player layouts: portrait and full screen, at the default
 * caption size and a large one. The speech is rolled up word by word, so a shot is one instant of it.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h800dp-xxhdpi")
class CaptionShotsTest {
    @get:Rule
    val rule = createComposeRule()

    /** YouTube-shaped automatic captions: a leading space per word, punctuation as segments of its own, a line break event between lines. */
    private val words = listOf(
        "But", " happy", " Friday", ",", " December", " 11th", ".", " Here", " we", " are", ",", " this", " week", " is", " finally",
        " over", ".", " >>", " Yes", ",", " and", " the", " Senate", " heard", " the", " usual", " speech", " about", " the", " budget", ".",
    )
    private val events = listOf(CaptionEvent(1_000, 14_000, words.mapIndexed { i, w -> CaptionSegment(1_000 + i * 350L, w) }))
    private val timeline = CaptionTimeline(events)
    private val state = PlayerUiState(videoId = "v", phase = Phase.READY, title = "Ep. 851", durationMs = 1_380_000, captionsOn = true)

    private fun shot(name: String, landscape: Boolean, size: Double, atMs: Long, controls: Boolean = false, fontScale: Float = 1f) {
        org.robolectric.RuntimeEnvironment.setFontScale(fontScale)
        org.robolectric.RuntimeEnvironment.setQualifiers(if (landscape) "w915dp-h412dp-xxhdpi" else "w400dp-h800dp-xxhdpi")
        rule.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    PlayerLayout(fullscreen = landscape, inPictureInPicture = false, below = {}) { m ->
                        PlayerContent(
                            TestPlayer(durationMs = 1_380_000, positionMs = atMs, playing = false), state, timeline,
                            PlayerActions(onFullscreen = {}, onPictureInPicture = {}, onBack = {}),
                            modifier = m, fullscreen = landscape, captionStyle = CaptionStyle(size = size), controlsInitiallyVisible = controls,
                        )
                    }
                }
            }
        }
        shadowOf(Looper.getMainLooper()).idle()
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("shots/captions-roll-$name.png")
    }

    @Test fun portraitDefault() = shot("portrait-default", false, 3.0, 6_400)
    @Test fun portraitLarge() = shot("portrait-large", false, 6.0, 6_400)
    @Test fun fullscreenDefault() = shot("fullscreen-default", true, 3.0, 6_400)
    @Test fun fullscreenLarge() = shot("fullscreen-large", true, 6.0, 6_400)
    @Test fun portraitControls() = shot("portrait-controls", false, 3.0, 6_400, controls = true)
    @Test fun fullscreenControls() = shot("fullscreen-controls", true, 3.0, 6_400, controls = true)
    @Test fun portraitFont13() = shot("portrait-font1.3", false, 3.0, 6_400, fontScale = 1.3f)
    @Test fun portraitFont20() = shot("portrait-font2.0", false, 3.0, 6_400, fontScale = 2.0f)
    @Test fun fullscreenFont20() = shot("fullscreen-font2.0", true, 3.0, 6_400, fontScale = 2.0f)

    /** The caption lines over a picture, so the box of each line shows: tight, one per line, no wrapped third line. */
    private fun boxes(name: String, size: Double, widthDp: Int) {
        rule.setContent {
            androidx.compose.foundation.layout.Box(
                Modifier.androidx_size(widthDp).background(androidx.compose.ui.graphics.Color(0xFF5B7F95)),
                contentAlignment = androidx.compose.ui.Alignment.BottomCenter,
            ) {
                CaptionLayer(timeline, 6_400, Modifier.fillMaxSize(), CaptionStyle(size = size))
            }
        }
        shadowOf(Looper.getMainLooper()).idle()
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("shots/captions-roll-boxes-$name.png")
    }

    private fun Modifier.androidx_size(widthDp: Int) = this.then(Modifier.width(widthDp.dp).height(225.dp))

    @Test fun boxesDefault() = boxes("default", 3.0, 400)
    @Test fun boxesLarge() = boxes("large", 6.0, 400)

    @Test
    fun `a line is never wider than the box at any size`() {
        for (size in listOf(3.0, 6.0)) for (width in listOf(360, 400, 915)) {
            val fontDp = captionFontDp(width * 9f / 16f, size)
            val chars = captionCharsPerLine((width * 0.9f - fontDp * 0.74f) * 2.75f, fontDp * 2.75f)
            for (t in 0L..14_000L step 100) {
                val lines = timeline.linesAt(t, chars)
                assertTrue("$size $width $t $lines", lines.size <= 2 && lines.all { it.length <= chars })
            }
        }
    }
}
