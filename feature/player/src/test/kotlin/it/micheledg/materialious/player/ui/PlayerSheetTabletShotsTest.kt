package it.micheledg.materialious.player.ui

import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import it.micheledg.materialious.player.Phase
import it.micheledg.materialious.player.PlayerUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The player sheet on a tablet: details beside the video in landscape, the bar as a card at the right. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1280dp-h800dp-xhdpi")
class PlayerSheetTabletShotsTest {
    @get:Rule val rule = createComposeRule()
    private val state = PlayerUiState(videoId = "v", phase = Phase.READY, title = "But what is a neural network?", author = "A channel", durationMs = 600_000)
    private var seenPane: WatchPane? = null
    private var seenSide = false

    private enum class Look(val label: String, val dark: Boolean, val fontScale: Float) {
        LIGHT("light", false, 1f), DARK("dark", true, 1f), LARGE("font20", false, 2f)
    }

    @Composable
    private fun Window(position: PlayerPosition) {
        val sheet = rememberPlayerSheetState(position)
        val side = rememberSidePane()
        seenSide = side
        BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
            val w = with(LocalDensity.current) { maxWidth.toPx() }
            val h = with(LocalDensity.current) { maxHeight.toPx() }
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                repeat(4) { Text("Feed video number ${it + 1}", Modifier.fillMaxWidth().height(120.dp).background(MaterialTheme.colorScheme.surfaceContainer).padding(12.dp)) }
            }
            PlayerSheet(
                state = sheet, dock = SheetDock(80f * 2, w, h), videoAspect = 16f / 9, full = false, onClose = {}, sidePane = side,
                miniBar = { MiniPlayerBar(TestPlayer(playing = true), state, onClose = {}) },
                below = {
                    val pane = LocalWatchPane.current
                    seenPane = pane
                    if (pane == null) {
                        Text("Details", Modifier.padding(16.dp))
                    } else {
                        androidx.compose.foundation.layout.Row(Modifier.fillMaxSize()) {
                            Column(Modifier.weight(1f)) {
                                Box(Modifier.height(pane.videoHeight))
                                Text("A video with a title (details under the video)", Modifier.padding(16.dp), style = MaterialTheme.typography.titleLarge)
                                repeat(3) { Text("Comment ${it + 1}", Modifier.padding(16.dp)) }
                            }
                            Column(Modifier.width(pane.side).fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLow).padding(top = 24.dp)) {
                                repeat(6) { Text("Up next ${it + 1}", Modifier.padding(16.dp)) }
                            }
                        }
                    }
                },
            ) {
                Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF1B3A63), Color(0xFFE08A3C)))))
            }
        }
    }

    private fun shoot(name: String, position: PlayerPosition) {
        val look = androidx.compose.runtime.mutableStateOf(Look.LIGHT)
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, look.value.fontScale)) {
                MaterialTheme(colorScheme = if (look.value.dark) darkColorScheme() else lightColorScheme()) { Window(position) }
            }
        }
        for (l in Look.entries) {
            look.value = l
            shadowOf(Looper.getMainLooper()).idle()
            rule.waitForIdle()
            rule.onRoot().captureRoboImage("shots/tablet-$name-${l.label}.png")
        }
    }

    @Test fun landscapeExpandedHasDetailsBesideTheVideo() {
        shoot("landscape-expanded", PlayerPosition.Expanded)
        assertEquals(true, seenSide)
        assertEquals(400.dp, seenPane?.side)
    }

    @Test fun landscapeBarIsACard() = shoot("landscape-bar", PlayerPosition.Minimized)

}

/** A phone, and a tablet's narrow portrait, keep the single column. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h800dp-xxhdpi")
class PhoneKeepsOneColumnTest {
    @get:Rule val rule = createComposeRule()

    @Test fun `no side pane on a phone`() {
        var side: Boolean? = null
        var pane: WatchPane? = WatchPane(1.dp, 1.dp)
        rule.setContent {
            MaterialTheme {
                side = rememberSidePane()
                PlayerSheet(
                    state = rememberPlayerSheetState(), dock = SheetDock(0f, 1_000f, 2_000f), videoAspect = 16f / 9, full = false, onClose = {}, sidePane = side == true,
                    miniBar = {}, below = { pane = LocalWatchPane.current },
                ) { Box(Modifier.fillMaxSize()) }
            }
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(false, side)
        assertEquals(null, pane)
    }
}

/** A phone on its side is wide but not tall: it stays full screen, as before. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w915dp-h412dp-xxhdpi")
class PhoneOnItsSideTest {
    @get:Rule val rule = createComposeRule()

    @Test fun `no side pane on a phone in landscape`() {
        var side: Boolean? = null
        rule.setContent { side = rememberSidePane() }
        assertEquals(false, side)
    }
}
