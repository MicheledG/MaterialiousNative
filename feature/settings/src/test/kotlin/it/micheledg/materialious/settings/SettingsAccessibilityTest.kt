package it.micheledg.materialious.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import it.micheledg.materialious.ui.shots.a11yProblems
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every row of Settings has a name and a 48dp target, at 2.0 text as at normal size. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h800dp-xxhdpi")
class SettingsAccessibilityTest {
    @get:Rule val rule = createComposeRule()

    private fun check(scale: Float, page: SettingsPage?) {
        rule.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, scale)) {
                SettingsHarness(page = page ?: SettingsPage.Home)
            }
        }
        rule.waitForIdle()
        assertEquals(emptyList<String>(), rule.a11yProblems())
    }

    @Test fun theSettingsListAtNormalText() = check(1f, null)
    @Test fun theSettingsListAtDoubleText() = check(2f, null)
    @Test fun thePlaybackPageAtDoubleText() = check(2f, SettingsPage.Playback)
    @Test fun theHomeFeedPageAtDoubleText() = check(2f, SettingsPage.HomeFeed)
}
