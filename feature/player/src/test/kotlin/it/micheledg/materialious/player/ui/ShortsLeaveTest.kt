package it.micheledg.materialious.player.ui

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import it.micheledg.materialious.player.PlaybackController
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ShortsLeaveTest {
    @get:Rule val rule = createComposeRule()

    private class Owner : LifecycleOwner {
        val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry
    }

    @Test fun leavingTheAppPausesTheShortAndComingBackGoesOn() {
        val controller = PlaybackController.get(ApplicationProvider.getApplicationContext<Application>())
        val owner = Owner()
        rule.runOnUiThread { owner.registry.currentState = Lifecycle.State.RESUMED }
        rule.setContent { CompositionLocalProvider(LocalLifecycleOwner provides owner) { ShortsSession() } }
        rule.runOnUiThread { controller.player.playWhenReady = true }
        rule.waitForIdle()

        rule.runOnUiThread { owner.registry.currentState = Lifecycle.State.CREATED }
        rule.runOnUiThread { assertFalse(controller.player.playWhenReady) }

        rule.runOnUiThread { owner.registry.currentState = Lifecycle.State.RESUMED }
        rule.runOnUiThread { assertTrue(controller.player.playWhenReady) }
    }
}
