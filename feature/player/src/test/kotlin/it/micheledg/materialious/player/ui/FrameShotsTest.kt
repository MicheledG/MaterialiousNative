package it.micheledg.materialious.player.ui

import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A test frame in place of video: fit against fill for each shape in full screen, and the portrait box for each shape. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w800dp-h360dp-xxhdpi")
class FrameShotsTest {
    @get:Rule val rule = createComposeRule()

    @Composable
    private fun Card(label: String) {
        Box(
            Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF1B5E8F), Color(0xFFC77D1F)))).border(6.dp, Color.White),
            contentAlignment = Alignment.Center,
        ) { Text(label, color = Color.White, style = MaterialTheme.typography.headlineMedium) }
    }

    private fun shoot(name: String, content: @Composable () -> Unit) {
        rule.setContent { MaterialTheme { Box(Modifier.background(Color.Black)) { content() } } }
        shadowOf(Looper.getMainLooper()).idle()
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("shots/$name.png")
    }

    private fun fullscreen(name: String, aspect: Float, mode: FrameMode, chip: Zoom? = null) = shoot("parity-fullscreen-$name-${mode.name.lowercase()}") {
        Box(Modifier.size(800.dp, 360.dp)) {
            VideoFrame(aspect, mode, Modifier.fillMaxSize()) { Card(name) }
            chip?.let { Badge(if (it == Zoom.FILL) "Zoomed to fill" else "Original", Modifier.align(Alignment.TopCenter).padding(top = 16.dp)) }
        }
    }

    @Test fun wideFit() = fullscreen("16x9", 16f / 9, FrameMode.FIT)
    @Test fun wideFill() = fullscreen("16x9", 16f / 9, FrameMode.FILL, Zoom.FILL)
    @Test fun fourThreeFit() = fullscreen("4x3", 4f / 3, FrameMode.FIT)
    @Test fun fourThreeFill() = fullscreen("4x3", 4f / 3, FrameMode.FILL, Zoom.FILL)
    @Test fun ultrawideFit() = fullscreen("21x9", 21f / 9, FrameMode.FIT)
    @Test fun ultrawideFill() = fullscreen("21x9", 21f / 9, FrameMode.FILL, Zoom.FILL)
    @Test fun verticalFit() = fullscreen("9x16", 9f / 16, FrameMode.FIT)
    @Test fun verticalFill() = fullscreen("9x16", 9f / 16, FrameMode.FILL, Zoom.FILL)
    @Test fun originalChip() = fullscreen("4x3-original", 4f / 3, FrameMode.FIT, Zoom.ORIGINAL)

    private fun portrait(name: String, aspect: Float) = rule.let {
        org.robolectric.RuntimeEnvironment.setQualifiers("w400dp-h800dp-xxhdpi")
        shoot("parity-portrait-$name") {
            PlayerLayout(fullscreen = false, inPictureInPicture = false, videoAspect = aspect, below = {
                Text("Watch details", Modifier.padding(16.dp), color = Color.White)
            }) { m ->
                Box(m.background(Color.Black)) { VideoFrame(aspect, FrameMode.FIT, Modifier.fillMaxSize()) { Card(name) } }
            }
        }
    }

    @Test fun portrait16x9() = portrait("16x9", 16f / 9)
    @Test fun portrait4x3() = portrait("4x3", 4f / 3)
    @Test fun portrait21x9() = portrait("21x9", 21f / 9)
    @Test fun portrait9x16() = portrait("9x16", 9f / 16)
}
