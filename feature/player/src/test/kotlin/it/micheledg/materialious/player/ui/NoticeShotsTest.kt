package it.micheledg.materialious.player.ui

import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import it.micheledg.materialious.ui.NoticeHost
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The skip notice and the manual Skip button over a video area, phone portrait, phone fullscreen and tablet, four looks each. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w900dp-h1200dp-xxhdpi")
class NoticeShotsTest {
    @get:Rule val rule = createComposeRule()

    private enum class Look(val label: String, val dark: Boolean, val font: Float) {
        Light("light", false, 1f), Dark("dark", true, 1f), Font13("font13", false, 1.3f), Font20("font20", false, 2f)
    }

    private fun shoot(device: String, size: DpSize, scene: String, notice: Boolean, button: Boolean) {
        rule.mainClock.autoAdvance = false
        val look = mutableStateOf(Look.Light)
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, look.value.font)) {
                MaterialTheme(colorScheme = if (look.value.dark) androidx.compose.material3.darkColorScheme() else androidx.compose.material3.lightColorScheme()) {
                    val host = remember { SnackbarHostState() }
                    val res = androidx.compose.ui.platform.LocalResources.current
                    val name = categoryLabel(res, "sponsor")
                    LaunchedEffect(look.value) { if (notice) host.showSnackbar(res.getString(it.micheledg.materialious.player.R.string.sponsorblock_skipped, name), res.getString(it.micheledg.materialious.player.R.string.sponsorblock_undo), duration = SnackbarDuration.Indefinite) }
                    Box(Modifier.size(size.width, size.height).background(Color(0xFF1B2A3A))) {
                        NoticeHost(host, Modifier.align(Alignment.BottomCenter), bottomInset = PLAYER_NOTICE_INSET)
                        if (button) SkipSegmentButton(res.getString(it.micheledg.materialious.player.R.string.sponsorblock_skip, name), {}, Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = PLAYER_NOTICE_INSET + 12.dp))
                    }
                }
            }
        }
        for (l in Look.entries) {
            look.value = l
            repeat(8) { rule.mainClock.advanceTimeBy(100); shadowOf(Looper.getMainLooper()).idle() }
            rule.onRoot().captureRoboImage("shots/$device-$scene-${l.label}.png")
        }
    }

    private val phone = DpSize(400.dp, 225.dp)
    private val landscape = DpSize(800.dp, 360.dp)
    private val tablet = DpSize(900.dp, 506.dp)

    @Test fun phoneNotice() = shoot("phone", phone, "skip-notice", notice = true, button = false)
    @Test fun phoneButton() = shoot("phone", phone, "skip-button", notice = false, button = true)
    @Test fun phoneFullscreenNotice() = shoot("phone-fullscreen", landscape, "skip-notice", notice = true, button = false)
    @Test fun phoneFullscreenButton() = shoot("phone-fullscreen", landscape, "skip-button", notice = false, button = true)
    @Test fun tabletNotice() = shoot("tablet", tablet, "skip-notice", notice = true, button = false)
    @Test fun tabletButton() = shoot("tablet", tablet, "skip-button", notice = false, button = true)
}
