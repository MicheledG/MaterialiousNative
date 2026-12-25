package it.micheledg.materialious.player

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import it.micheledg.materialious.player.service.PlaybackService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import it.micheledg.materialious.player.playback.Sleep
import org.junit.Test
import kotlinx.coroutines.launch
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlaybackControllerTest {
    @Test
    fun `dismissing picture in picture pauses and lets the media session service go`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val controller = PlaybackController.get(app)
        controller.player.playWhenReady = true
        shadowOf(android.os.Looper.getMainLooper()).idle()

        controller.pauseAndDropSession()
        shadowOf(android.os.Looper.getMainLooper()).idle()

        assertFalse(controller.player.playWhenReady)
        val stopped = shadowOf(app).nextStoppedService
        assertEquals(PlaybackService::class.java.name, stopped?.component?.className)
    }

    private fun controller(autoplayNext: Boolean, playsOn: () -> Boolean = { false }, opened: MutableList<String>): PlaybackController {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val controller = PlaybackController.get(app)
        controller.env = PlayerEnvironment(
            backend = it.micheledg.materialious.network.BackendClient("http://localhost"),
            prefs = PlayerPrefs(autoplayNext = autoplayNext),
            onEnded = { opened += "next" },
            playsOn = playsOn,
        )
        controller.setAutoplay(autoplayNext)
        controller.setSleep(Sleep.Off)
        controller.endedHandled = false
        controller.cancelAutoplay()
        return controller
    }

    @Test
    fun `a video that ends with autoplay on starts the countdown`() {
        val controller = controller(autoplayNext = true, opened = mutableListOf())
        controller.endedForTest()
        assertTrue(controller.upNext.value)
    }

    @Test
    fun `a video that ends with autoplay off does nothing`() {
        val controller = controller(autoplayNext = false, opened = mutableListOf())
        controller.endedForTest()
        assertFalse(controller.upNext.value)
    }

    @Test
    fun `the autoplay switch on the player decides, not the setting it started from`() {
        val controller = controller(autoplayNext = false, opened = mutableListOf())
        controller.setAutoplay(true)
        controller.endedForTest()
        assertTrue(controller.upNext.value)
    }

    @Test
    fun `a playlist with a next video goes on even with autoplay off`() {
        val controller = controller(autoplayNext = false, playsOn = { true }, opened = mutableListOf())
        controller.endedForTest()
        assertTrue(controller.upNext.value)
    }

    @Test
    fun `end of video on the sleep timer wins over autoplay and over a playlist`() {
        val controller = controller(autoplayNext = true, playsOn = { true }, opened = mutableListOf())
        controller.player.playWhenReady = true
        controller.setSleep(Sleep.EndOfVideo)
        controller.endedForTest()
        assertFalse(controller.upNext.value)
        assertEquals(Sleep.Off, controller.sleep.value)
        assertFalse(controller.player.playWhenReady)
    }

    @Test
    fun `the countdown opens the next video once`() {
        val opened = mutableListOf<String>()
        val controller = controller(autoplayNext = true, opened = opened)
        controller.endedForTest()
        controller.autoplayNow()
        controller.autoplayNow()
        assertEquals(listOf("next"), opened)
    }

    @Test
    fun `with no page to count down on, what comes next starts at once`() {
        val opened = mutableListOf<String>()
        val controller = controller(autoplayNext = true, opened = opened)
        controller.countdownShown = { false }
        try {
            controller.endedForTest()
        } finally {
            controller.countdownShown = { true }
        }
        assertEquals(listOf("next"), opened)
        assertFalse(controller.upNext.value)
    }

    @Test
    fun `captions that could not be read are off again and it is said`() = kotlinx.coroutines.test.runTest(kotlinx.coroutines.test.UnconfinedTestDispatcher()) {
        val controller = controller(autoplayNext = false, opened = mutableListOf())
        var said = 0
        val collect = launch { controller.captionsFailed.collect { said++ } }
        controller.captionsFetched(null)
        assertEquals(1, said)
        assertFalse(controller.state.value.captionsOn)
        collect.cancel()
    }

    private fun PlaybackController.endedForTest() {
        // The player's own ended callback needs a loaded video; this is the same entry point it calls.
        onEnded()
        shadowOf(android.os.Looper.getMainLooper()).idle()
    }
}
