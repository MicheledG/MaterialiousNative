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
    fun `a live starts at its edge whatever start was asked or saved`() {
        assertEquals(androidx.media3.common.C.TIME_UNSET, PlaybackController.startPosition(true, 90_000, null))
        assertEquals(androidx.media3.common.C.TIME_UNSET, PlaybackController.startPosition(true, 0, 90_000))
        assertEquals(90_000L, PlaybackController.startPosition(false, 90_000, null))
        assertEquals(60_000L, PlaybackController.startPosition(false, 0, 60_000))
        assertEquals(0L, PlaybackController.startPosition(false, 0, null))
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

    @Test
    fun `the video being replaced stays in the player, paused, until the next one takes its place`() {
        val controller = controller(autoplayNext = false, opened = mutableListOf())
        val environment = controller.env!!
        controller.stop()
        controller.player.setMediaItem(androidx.media3.common.MediaItem.fromUri("https://example.org/old.mp4"))
        controller.player.playWhenReady = true

        controller.play(environment, "next-video")
        shadowOf(android.os.Looper.getMainLooper()).idle()

        // An empty player would take the service out of the foreground.
        assertEquals(1, controller.player.mediaItemCount)
        assertFalse(controller.player.playWhenReady)
        assertTrue(org.robolectric.shadows.ShadowPowerManager.getLatestWakeLock().isHeld)
        // Play on the lock screen meanwhile does not bring the old one back.
        controller.player.play()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertFalse(controller.player.playWhenReady)

        controller.stop()
        assertEquals(0, controller.player.mediaItemCount)
        assertFalse(org.robolectric.shadows.ShadowPowerManager.getLatestWakeLock().isHeld)
    }

    @Test
    fun `a live starts at normal speed whatever the default`() {
        val controller = controller(autoplayNext = false, opened = mutableListOf())
        controller.stop()
        assertEquals(1f, controller.loadSpeed(1.5f, isLive = true), 0f)
        assertEquals(1.5f, controller.loadSpeed(1.5f, isLive = false), 0f)
    }

    @Test
    fun `the speed chosen is kept for the next load, a held one is not`() {
        val controller = controller(autoplayNext = false, opened = mutableListOf())
        val environment = controller.env!!
        controller.stop()
        controller.play(environment, "speed-video")
        assertEquals(1.25f, controller.loadSpeed(1.25f), 0f)

        controller.player.setPlaybackSpeed(1.5f)
        controller.holdSpeed(true)
        controller.player.setPlaybackSpeed(2f)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(1.5f, controller.loadSpeed(1f), 0f)
        // The same video again keeps it, another one starts from the setting.
        controller.play(environment, "speed-video", force = true)
        assertEquals(1.5f, controller.loadSpeed(1f), 0f)
        controller.holdSpeed(false)
        controller.play(environment, "other-video")
        assertEquals(1f, controller.loadSpeed(1f), 0f)
        controller.stop()
        controller.player.setPlaybackSpeed(1f)
    }

    private fun env() = PlayerEnvironment(backend = it.micheledg.materialious.network.BackendClient("http://localhost"))

    @Test
    fun `a video opened while Shorts fades away is not stopped by it`() {
        val controller = PlaybackController.get(ApplicationProvider.getApplicationContext<Application>())
        controller.playShort(env(), "short")
        controller.play(env(), "linked")
        controller.leaveShorts()
        assertEquals("linked", controller.state.value.videoId)
        controller.stop()
    }

    @Test
    fun `the Shorts tab that fades away does not stop the viewer opened over it`() {
        val controller = PlaybackController.get(ApplicationProvider.getApplicationContext<Application>())
        val tab = controller.enterShorts()
        controller.playShort(env(), "one")
        val viewer = controller.enterShorts()
        controller.playShort(env(), "two")
        controller.holdShort(true, tab)
        controller.leaveShorts(tab)
        assertEquals("two", controller.state.value.videoId)
        assertEquals(false, controller.holding)
        assertEquals(androidx.media3.common.Player.REPEAT_MODE_ONE, controller.player.repeatMode)
        controller.leaveShorts(viewer)
        assertEquals(null, controller.state.value.videoId)
    }

    @Test
    fun `leaving Shorts stops its video and ends the repeating and the mute`() {
        val controller = PlaybackController.get(ApplicationProvider.getApplicationContext<Application>())
        controller.playShort(env(), "short")
        controller.player.repeatMode = androidx.media3.common.Player.REPEAT_MODE_ONE
        controller.player.volume = 0f
        controller.leaveShorts()
        assertEquals(null, controller.state.value.videoId)
        assertEquals(androidx.media3.common.Player.REPEAT_MODE_OFF, controller.player.repeatMode)
        assertEquals(1f, controller.player.volume)
    }

    @Test
    fun `closing the player forgets the end of video timer and keeps one in minutes`() {
        val controller = controller(autoplayNext = true, opened = mutableListOf())
        controller.setSleep(Sleep.EndOfVideo)
        controller.stop()
        assertEquals(Sleep.Off, controller.sleep.value)
        controller.setSleep(Sleep.After(30))
        controller.stop()
        assertEquals(Sleep.After(30), controller.sleep.value)
        controller.profileLeft()
        assertEquals(Sleep.Off, controller.sleep.value)
    }
}
