package it.micheledg.materialious.player

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import it.micheledg.materialious.player.service.PlaybackService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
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
}
