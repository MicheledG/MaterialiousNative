package it.micheledg.materialious.player.ui

import androidx.activity.ComponentActivity
import android.content.res.Configuration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.view.WindowCompat
import it.micheledg.materialious.ui.LocalCovered
import it.micheledg.materialious.ui.LocalDarkTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "notnight")
class DarkStatusBarTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun darkIcons() = WindowCompat.getInsetsController(rule.activity.window, rule.activity.window.decorView).isAppearanceLightStatusBars

    private fun leaving(appDark: Boolean) {
        val active = mutableStateOf(true)
        rule.setContent { CompositionLocalProvider(LocalDarkTheme provides appDark) { DarkStatusBar(rule.activity, active.value) } }
        rule.waitForIdle()
        assertFalse(darkIcons())
        active.value = false
        rule.waitForIdle()
    }

    @Test fun `leaving the player in a dark app on a light phone keeps the clock light`() {
        leaving(appDark = true)
        assertFalse(darkIcons())
    }

    @Test fun `leaving the player in a light app gives dark icons back`() {
        leaving(appDark = false)
        assertTrue(darkIcons())
    }

    @Test fun `a player that fades out leaves the bar to the one that took its place`() {
        val old = mutableStateOf(true)
        val new = mutableStateOf(false)
        rule.setContent {
            CompositionLocalProvider(LocalDarkTheme provides false) {
                if (old.value) DarkStatusBar(rule.activity, true)
                if (new.value) DarkStatusBar(rule.activity, true)
            }
        }
        new.value = true
        rule.waitForIdle()
        old.value = false
        rule.waitForIdle()
        assertFalse(darkIcons())
        new.value = false
        rule.waitForIdle()
        assertTrue(darkIcons())
    }

    @Test fun `a screen laid over the player takes the bar back`() {
        val covered = mutableStateOf(false)
        rule.setContent {
            CompositionLocalProvider(LocalDarkTheme provides false, LocalCovered provides covered.value) { DarkStatusBar(rule.activity, true) }
        }
        rule.waitForIdle()
        assertFalse(darkIcons())
        covered.value = true
        rule.waitForIdle()
        assertTrue(darkIcons())
        covered.value = false
        rule.waitForIdle()
        assertFalse(darkIcons())
    }

    @Test fun `the clock stays light when the window comes back from another size`() {
        val configuration = mutableStateOf(Configuration(rule.activity.resources.configuration))
        rule.setContent {
            CompositionLocalProvider(LocalDarkTheme provides false, LocalConfiguration provides configuration.value) { DarkStatusBar(rule.activity, true) }
        }
        rule.waitForIdle()
        // What the activity does by itself at a configuration change.
        rule.runOnUiThread { WindowCompat.getInsetsController(rule.activity.window, rule.activity.window.decorView).isAppearanceLightStatusBars = true }
        configuration.value = Configuration(configuration.value).apply { screenWidthDp += 100 }
        rule.waitForIdle()
        assertFalse(darkIcons())
    }
}
