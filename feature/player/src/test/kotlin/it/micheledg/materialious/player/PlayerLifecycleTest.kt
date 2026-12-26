package it.micheledg.materialious.player

import android.app.Application
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import it.micheledg.materialious.player.playback.ManifestKind
import androidx.test.core.app.ApplicationProvider
import it.micheledg.materialious.network.BackendClient
import it.micheledg.materialious.player.service.PlaybackService
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    /** A manifest offers no choice of quality: one picked on the video before would hold a live down with no way back. */
    @Test
    fun `a quality picked before does not cap a stream that offers none`() {
        val player = PlaybackController.get(app).player
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setMaxVideoSize(Int.MAX_VALUE, 144).setMinVideoSize(0, 144).build()
        loadWith("live") {}
        assertTrue(player.trackSelectionParameters.maxVideoHeight >= 720)
        assertEquals(0, player.trackSelectionParameters.minVideoHeight)
    }

    /** Opens a video whose load ends, after its tries, on the fallback stream; [during] runs while it is loading. */
    private fun loadWith(videoId: String, during: (PlaybackController) -> Unit): PlaybackController {
        val controller = PlaybackController.get(app)
        server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
            override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest) = MockResponse().setResponseCode(500)
        }
        val environment = PlayerEnvironment(
            backend = BackendClient(server.url("/").toString()),
            fallback = { FallbackStream(server.url("/a.m3u8").toString(), ManifestKind.HLS) },
        )
        controller.play(environment, videoId)
        idle()
        during(controller)
        var waited = 0
        while (controller.state.value.phase == Phase.LOADING && waited++ < 400) {
            Thread.sleep(10)
            shadowOf(Looper.getMainLooper()).idleFor(500, TimeUnit.MILLISECONDS)
        }
        assertEquals(Phase.READY, controller.state.value.phase)
        return controller
    }

    @Test
    fun `a load left alone ends playing`() {
        assertTrue(loadWith("plays000000") {}.player.playWhenReady)
    }

    @Test
    fun `dismissing picture in picture during a load leaves it paused when it ends`() {
        assertFalse(loadWith("dismissed00") { it.pauseAndDropSession() }.player.playWhenReady)
    }

    @Test
    fun `a pause from the notification or the sleep timer holds for the load under way`() {
        assertFalse(loadWith("session0000") { it.sessionPlayer.pause() }.player.playWhenReady)
        PlaybackController.get(app).stop()
        assertFalse(loadWith("viewer00000") { it.pause() }.player.playWhenReady)
    }

    @Test
    fun `a load that will end paused says so until it is played or replaced`() {
        val controller = loadWith("told0000000") { c -> assertFalse(c.pausedWhileLoading); c.pause(); assertTrue(c.pausedWhileLoading) }
        controller.play(environment(), "clip1")
        assertFalse(controller.pausedWhileLoading)
    }

    @Test
    fun `play asked again during the load takes the pause back`() {
        assertTrue(loadWith("again000000") { it.pause(); it.sessionPlayer.play() }.player.playWhenReady)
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
