package it.micheledg.materialious.player

import android.app.Application
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.test.core.app.ApplicationProvider
import it.micheledg.materialious.network.BackendClient
import it.micheledg.materialious.player.service.PlaybackService
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

/** One player for the whole process: opening videos one after another and leaving must leave nothing behind. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlayerLifecycleTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val server = MockWebServer()

    @Before fun start() = server.start()

    @After fun stop() {
        PlaybackController.get(app).stop()
        idle()
        server.shutdown()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun environment() = PlayerEnvironment(
        backend = BackendClient(server.url("/").toString()),
        debugClip = { id -> if (id.startsWith("clip")) MediaItem.fromUri("asset:///$id.mp4") else null },
    )

    @Test
    fun `many videos in a row keep one player with one item, and leaving empties it and ends the service`() {
        val controller = PlaybackController.get(app)
        val player = controller.player
        val environment = environment()
        repeat(20) { controller.play(environment, "clip$it") }
        idle()
        assertSame(player, PlaybackController.get(app).player)
        assertEquals(1, player.mediaItemCount)

        controller.stop()
        idle()
        assertEquals(0, player.mediaItemCount)
        // Idle is the state in which ExoPlayer holds no decoder.
        assertEquals(Player.STATE_IDLE, player.playbackState)
        assertEquals(Phase.IDLE, controller.state.value.phase)
        assertEquals(PlaybackService::class.java.name, shadowOf(app).nextStoppedService?.component?.className)
    }

    @Test
    fun `a load left behind by the next video does not mark that video as failed`() {
        val controller = PlaybackController.get(app)
        val environment = environment()
        // The first video's load is still waiting for the server when the second is opened.
        server.enqueue(MockResponse().setResponseCode(401).setHeadersDelay(400, TimeUnit.MILLISECONDS))
        controller.play(environment, "slow0000000")
        idle()
        server.takeRequest(5, TimeUnit.SECONDS)
        controller.play(environment, "clip-next")
        // The blocked call comes back on its thread; what it posts to the main thread runs here.
        repeat(30) {
            Thread.sleep(50)
            idle()
        }
        assertEquals("clip-next", controller.state.value.videoId)
        assertNotEquals(Phase.FAILED, controller.state.value.phase)
        assertTrue(controller.state.value.failure == null)
    }
}
