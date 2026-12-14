package it.micheledg.materialious.app.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import it.micheledg.materialious.app.data.FeedState
import it.micheledg.materialious.app.design.PHONE
import it.micheledg.materialious.app.design.Samples
import it.micheledg.materialious.feed.Profile
import it.micheledg.materialious.feed.TopicEntry
import it.micheledg.materialious.ui.shots.a11yProblems
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every control on the main screens has a name TalkBack can say and a target of 48dp, at normal and 2.0 text. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = PHONE)
class AccessibilityTest {
    @get:Rule val compose = createComposeRule()

    private val minute = Samples.NOW * 1000 / 60_000
    private val profile = Profile(topics = mapOf("pasta carbonara" to mapOf("d1" to TopicEntry(5.0, minute)), "rust" to mapOf("d1" to TopicEntry(3.0, minute))))

    private fun show(scale: Float, content: @androidx.compose.runtime.Composable () -> Unit) = compose.setContent {
        val d = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(d.density, scale)) { MaterialiousTheme(dynamic = false) { content() } }
    }

    private fun check(scale: Float, content: @androidx.compose.runtime.Composable () -> Unit) {
        show(scale, content)
        compose.waitForIdle()
        assertEquals(emptyList<String>(), compose.a11yProblems())
    }

    @Test fun homeAtNormalText() = check(1f) { TabScreen(Tab.Home, Samples.alice, Samples.profiles, Samples.settings, Samples.feed, ShellActions(home = HomeActions(profile = profile)), now = Samples.NOW) }
    @Test fun homeAtDoubleText() = check(2f) { TabScreen(Tab.Home, Samples.alice, Samples.profiles, Samples.settings, Samples.feed, ShellActions(home = HomeActions(profile = profile)), now = Samples.NOW) }
    @Test fun subscriptionsAtDoubleText() = check(2f) { TabScreen(Tab.Subscriptions, Samples.alice, Samples.profiles, Samples.settings, Samples.feed, ShellActions(), now = Samples.NOW) }
    @Test fun youAtDoubleText() = check(2f) { TabScreen(Tab.You, Samples.alice, Samples.profiles, Samples.settings, Samples.feed, ShellActions(), now = Samples.NOW) }
}
