package it.micheledg.materialious.player.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.down
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.moveTo
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import it.micheledg.materialious.player.Phase
import it.micheledg.materialious.player.PlayerUiState
import it.micheledg.materialious.player.chapters.Chapter
import it.micheledg.materialious.player.chapters.Chapters
import it.micheledg.materialious.player.playback.FrameSource
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders of the player sheet at rest and mid-drag (the video follows the finger; the page below it fades, the navigation shows
 * through), of the bar, and of the seek preview over the thumb. The video is a gradient stand-in: a surface view draws nothing on the JVM.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h800dp-xxhdpi")
class PlayerSheetShotsTest {
    @get:Rule val rule = createComposeRule()
    private val state = PlayerUiState(videoId = "v", phase = Phase.READY, title = "A video with a title long enough to run past the end", author = "A channel", durationMs = 600_000)
    private lateinit var sheet: PlayerSheetState

    @Composable
    private fun Window(player: TestPlayer, position: PlayerPosition) {
        sheet = rememberPlayerSheetState(position)
        val bottomBar = 80.dp
        val bottomPx = with(LocalDensity.current) { bottomBar.toPx() }
        MaterialTheme {
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
                val heightPx = with(LocalDensity.current) { maxHeight.toPx() }
                val widthPx = with(LocalDensity.current) { maxWidth.toPx() }
                // What is under the player: the feed and the navigation bar.
                Column(Modifier.fillMaxSize().padding(16.dp)) {
                    repeat(6) { Text("Feed video number ${it + 1}", Modifier.fillMaxWidth().height(120.dp).background(MaterialTheme.colorScheme.surfaceContainer).padding(12.dp), style = MaterialTheme.typography.titleMedium) }
                }
                NavigationBar(Modifier.align(Alignment.BottomCenter)) {
                    NavigationBarItem(true, {}, { Icon(Icons.Filled.Home, null) }, label = { Text("Home") })
                    NavigationBarItem(false, {}, { Icon(Icons.Filled.Subscriptions, null) }, label = { Text("Channels") })
                    NavigationBarItem(false, {}, { Icon(Icons.Filled.AccountCircle, null) }, label = { Text("You") })
                }
                PlayerSheet(
                    state = sheet, dock = SheetDock(0f, widthPx, heightPx - bottomPx), videoAspect = 16f / 9, full = false, onClose = {},
                    miniBar = { MiniPlayerBar(player, state, onClose = {}) },
                    below = {
                        Text("A video with a title long enough to run past the end", Modifier.padding(16.dp), style = MaterialTheme.typography.titleLarge)
                        Text("A channel  -  1.2M views  -  3 days ago", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodyMedium)
                        repeat(4) { Text("Comment ${it + 1}: this is what people wrote below the video.", Modifier.padding(16.dp)) }
                    },
                ) {
                    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF1B3A63), Color(0xFFE08A3C)))))
                }
            }
        }
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
        rule.waitForIdle()
    }

    private fun shoot(name: String, position: PlayerPosition, playing: Boolean = true, progress: Float? = null) {
        rule.setContent { Window(TestPlayer(playing = playing), position) }
        idle()
        if (progress != null) {
            // Held at that share of the way, as a finger would.
            val distance = sheet.draggable.anchors.positionOf(PlayerPosition.Minimized)
            rule.runOnUiThread { sheet.draggable.dispatchRawDelta(distance * (1f - progress)) }
            idle()
        }
        rule.onRoot().captureRoboImage("shots/$name.png")
    }

    @Test fun expanded() = shoot("sheet-expanded", PlayerPosition.Expanded)

    @Test fun dragHalfWay() = shoot("sheet-drag-50", PlayerPosition.Expanded, progress = 0.5f)

    @Test fun dragQuarterWay() = shoot("sheet-drag-25", PlayerPosition.Expanded, progress = 0.25f)

    @Test fun barPlaying() = shoot("sheet-bar-playing", PlayerPosition.Minimized)

    @Test fun barPaused() = shoot("sheet-bar-paused", PlayerPosition.Minimized, playing = false)

    private fun frame(): FrameSource {
        val bitmap = Bitmap.createBitmap(160, 90, Bitmap.Config.ARGB_8888)
        val paint = Paint().apply { shader = LinearGradient(0f, 0f, 160f, 90f, 0xFF2E7D32.toInt(), 0xFFFFC107.toInt(), Shader.TileMode.CLAMP) }
        Canvas(bitmap).drawRect(0f, 0f, 160f, 90f, paint)
        val image = bitmap.asImageBitmap()
        return FrameSource { image }
    }

    @Test
    fun seekPreview() {
        val chapters = Chapters(listOf(Chapter(0, "Introduction"), Chapter(60_000, "What are neurons?"), Chapter(180_000, "Layers"), Chapter(400_000, "Outro")))
        rule.setContent {
            MaterialTheme {
                Box(Modifier.fillMaxWidth().height(225.dp)) {
                    PlayerContent(
                        TestPlayer(positionMs = 5_000, playing = false), state.copy(chapters = chapters), null, PlayerActions(onFullscreen = {}, onPictureInPicture = {}, onBack = {}),
                        modifier = Modifier.fillMaxSize(), frames = frame(),
                    )
                }
            }
        }
        idle()
        rule.onNodeWithContentDescription("Seek bar").performTouchInput { down(Offset(width * 0.4f, height / 2f)); moveTo(Offset(width * 0.45f, height / 2f)) }
        idle()
        rule.mainClock.advanceTimeBy(400)
        idle()
        rule.onRoot().captureRoboImage("shots/seek-preview.png")
    }
}
