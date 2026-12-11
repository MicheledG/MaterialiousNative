package it.micheledg.materialious.player.ui

import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Dragging the picture-in-picture window to its X stops the video; opening the window again does not. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PipDismissTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private var dismissed = 0

    private fun host() {
        rule.setContent { PipDismissEffect(rule.activity) { dismissed++ } }
        rule.waitForIdle()
    }

    private fun modeChanged(inPictureInPicture: Boolean) = rule.runOnUiThread { rule.activity.onPictureInPictureModeChanged(inPictureInPicture, Configuration()) }

    @Test
    fun `leaving picture in picture while the activity is stopped is a dismissal`() {
        host()
        modeChanged(true)
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        modeChanged(false)
        assertEquals(1, dismissed)
    }

    @Test
    fun `leaving picture in picture into a resumed activity is the viewer opening it again`() {
        host()
        modeChanged(true)
        modeChanged(false)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.waitForIdle()
        assertEquals(0, dismissed)
    }

    @Test
    fun `a stop right after leaving picture in picture, before any resume, is a dismissal`() {
        host()
        modeChanged(true)
        modeChanged(false)
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rule.waitForIdle()
        assertEquals(1, dismissed)
    }

    @Test
    fun `a stop while still in picture in picture is not one`() {
        host()
        modeChanged(true)
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rule.waitForIdle()
        assertEquals(0, dismissed)
    }

    @Test
    fun `the detector asks once per dismissal`() {
        var calls = 0
        val detector = PipDismissDetector { calls++ }
        detector.onModeChanged(true, Lifecycle.State.STARTED)
        detector.onModeChanged(false, Lifecycle.State.CREATED)
        detector.onLifecycle(Lifecycle.Event.ON_STOP)
        assertEquals(1, calls)
    }
}
