package it.micheledg.materialious.player.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackMetricsTest {
    private var now = 1_000L
    private val m = PlaybackMetrics { now }

    @Test
    fun `start time runs from the request to the first frame`() {
        m.requested(); now += 2_300; m.firstFrame(); now += 5_000; m.firstFrame()
        assertEquals(2_300, m.startMs)
    }

    @Test
    fun `buffering before the first frame and after a seek is not a stall`() {
        m.requested(); m.onBuffering(true, true); now += 1_000; m.onBuffering(false, true); m.firstFrame()
        m.seekStarted(); m.onBuffering(true, true); now += 800; m.onBuffering(false, true)
        assertEquals(0, m.stalls)
    }

    @Test
    fun `a stall counts once with its length`() {
        m.requested(); now += 500; m.firstFrame()
        m.onBuffering(true, true); m.onBuffering(true, true); now += 3_000; m.onBuffering(false, true)
        m.onBuffering(true, true); now += 400; m.onBuffering(false, true)
        assertEquals(2, m.stalls)
        assertEquals(3_400, m.stallMs)
    }

    @Test
    fun `buffering while paused is not a stall`() {
        m.requested(); m.firstFrame(); m.onBuffering(true, false)
        assertEquals(0, m.stalls)
    }
}
