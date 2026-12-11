package it.micheledg.materialious.player.ui

import android.os.Looper
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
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

/**
 * The text in the player sheet (the watch page's title and channel, the bar's title) takes its colour from the theme. The sheet
 * paints its own surface rather than sitting in a Surface, so it has to provide the content colour itself; before it did, a Text
 * with no colour was near-black and unreadable on a dark scheme, most visibly a warm one. Every shot here is made without a
 * Surface around the sheet, as the app has it.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h800dp-xxhdpi")
class PlayerSheetContrastTest {
    @get:Rule val rule = createComposeRule()
    private val state = PlayerUiState(videoId = "v", phase = Phase.READY, title = "Ep. 851: a title long enough to run on", author = "A channel", durationMs = 600_000)

    private val warmDark: ColorScheme = darkColorScheme(
        primary = Color(0xFFFFB68A), onPrimary = Color(0xFF512300), surface = Color(0xFF1F1612), onSurface = Color(0xFFEFDFD7),
        surfaceContainerHigh = Color(0xFF2E231D), background = Color(0xFF1F1612), onBackground = Color(0xFFEFDFD7),
    )
    private val warmLight: ColorScheme = lightColorScheme(
        primary = Color(0xFF8F4C1B), surface = Color(0xFFFFF8F5), onSurface = Color(0xFF241A14),
        surfaceContainerHigh = Color(0xFFF2E3DB), background = Color(0xFFFFF8F5), onBackground = Color(0xFF241A14),
    )

    private fun contrast(a: Color, b: Color): Double {
        val l1 = a.luminance().toDouble()
        val l2 = b.luminance().toDouble()
        return (maxOf(l1, l2) + 0.05) / (minOf(l1, l2) + 0.05)
    }

    private val seen = mutableMapOf<String, Color>()

    @Composable
    private fun Probe(key: String) {
        seen[key] = LocalContentColor.current
        Text(key, Modifier.padding(16.dp))
    }

    private fun show(scheme: ColorScheme, position: PlayerPosition, fontScale: Float = 1f) {
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                MaterialTheme(colorScheme = scheme) {
                    val sheet = rememberPlayerSheetState(position)
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        val w = with(LocalDensity.current) { maxWidth.toPx() }
                        val h = with(LocalDensity.current) { maxHeight.toPx() }
                        PlayerSheet(
                            sheet, SheetDock(0f, w, h), 16f / 9, false, {},
                            miniBar = { MiniPlayerBar(TestPlayer(), state, {}) },
                            below = {
                                Probe("Video title")
                                Probe("Channel name")
                            },
                        ) { Box(Modifier.fillMaxSize()) }
                    }
                }
            }
        }
        shadowOf(Looper.getMainLooper()).idle()
        rule.waitForIdle()
    }

    @Test
    fun `details text is on-surface and reads on the surface in a warm dark scheme`() {
        show(warmDark, PlayerPosition.Expanded)
        for (key in listOf("Video title", "Channel name")) {
            assertEquals(key, warmDark.onSurface, seen[key])
            assertTrue(key, contrast(seen.getValue(key), warmDark.surface) >= 4.5)
        }
        rule.onRoot().captureRoboImage("shots/sheet-contrast-warm-dark.png")
    }

    @Test
    fun `details text is on-surface and reads on the surface in a warm light scheme`() {
        show(warmLight, PlayerPosition.Expanded)
        for (key in listOf("Video title", "Channel name")) {
            assertEquals(key, warmLight.onSurface, seen[key])
            assertTrue(key, contrast(seen.getValue(key), warmLight.surface) >= 4.5)
        }
        rule.onRoot().captureRoboImage("shots/sheet-contrast-warm-light.png")
    }

    @Test
    fun `details text reads at twice the font size`() {
        show(warmDark, PlayerPosition.Expanded, fontScale = 2f)
        rule.onRoot().captureRoboImage("shots/sheet-contrast-warm-dark-font20.png")
    }

    @Test
    fun `the mini bar title is on-surface and reads on the bar in a warm dark scheme`() {
        show(warmDark, PlayerPosition.Minimized)
        assertTrue(contrast(warmDark.onSurface, warmDark.surfaceContainerHigh) >= 4.5)
        rule.onRoot().captureRoboImage("shots/sheet-contrast-mini-warm-dark.png")
    }
}
