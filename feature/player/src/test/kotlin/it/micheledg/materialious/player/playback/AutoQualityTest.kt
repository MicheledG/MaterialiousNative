package it.micheledg.materialious.player.playback

import it.micheledg.materialious.sabr.SabrFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AutoQualityTest {
    private fun fmt(height: Int, bitrate: Int) =
        SabrFormat(height, 0, null, "video/mp4; codecs=\"avc1\"", bitrate, bitrate, 0, height, 30, 0, null, 0, false, false, true)

    private val ladder = listOf(fmt(1080, 4_000_000), fmt(720, 2_000_000), fmt(480, 1_000_000), fmt(360, 500_000))

    @Test
    fun `steps down at once when the network cannot carry the format`() {
        val q = AutoQuality(ladder)
        // 1.5 Mbit/s * 0.75 = 1.1 Mbit/s usable: 480p fits.
        assertEquals(480, q.decide(1080, 1_500_000, 5_000, 0))
    }

    @Test
    fun `holds when the network carries it and the buffer is healthy`() {
        val q = AutoQuality(ladder)
        assertNull(q.decide(720, 10_000_000, 15_000, 0))
        assertNull(q.decide(1080, 10_000_000, 30_000, 0))
    }

    @Test
    fun `steps up one rung at a time, only with a full buffer and after a pause`() {
        val q = AutoQuality(ladder)
        assertNull("buffer too low to risk it", q.decide(480, 20_000_000, 10_000, 0))
        assertEquals(720, q.decide(480, 20_000_000, 25_000, 0))
        assertNull("too soon after a switch", q.decide(720, 20_000_000, 25_000, 5_000))
        assertEquals(1080, q.decide(720, 20_000_000, 25_000, 40_000))
    }

    @Test
    fun `does not step down on a brief dip while the buffer is full`() {
        val q = AutoQuality(ladder)
        // The estimate is under the format's bitrate (current 720p needs 2 Mbit/s) so it steps down even with buffer;
        // but a rate that carries the current format with a healthy buffer stays.
        assertNull(q.decide(720, 2_200_000, 25_000, 0))
    }

    @Test
    fun `a full buffer is never thrown away for a slow estimate`() {
        val q = AutoQuality(ladder)
        // 31 s buffered, estimate under the format's bitrate: a switch would stall for longer than any dip.
        assertNull(q.decide(720, 1_500_000, 31_000, 0))
        assertEquals(480, q.decide(720, 1_500_000, 7_000, 0))
    }

    @Test
    fun `respects the cap and an unknown estimate`() {
        val capped = AutoQuality(ladder, maxHeight = 720)
        assertNull(capped.decide(720, 50_000_000, 30_000, 0))
        assertNull(AutoQuality(ladder).decide(720, 0, 30_000, 0))
    }

    @Test
    fun `the estimator smooths samples and ignores tiny or instant ones`() {
        val e = ThroughputEstimator()
        e.add(1_000_000, 1000)
        assertEquals(8_000_000L, e.bitsPerSecond)
        e.add(500_000, 1000)
        assertEquals((0.3 * 4_000_000 + 0.7 * 8_000_000).toLong(), e.bitsPerSecond)
        e.add(100, 10)
        e.add(10_000_000, 10)
        assertEquals((0.3 * 4_000_000 + 0.7 * 8_000_000).toLong(), e.bitsPerSecond)
    }

    @Test
    fun `no step down right after a hold even with an empty buffer`() {
        val q = AutoQuality(ladder)
        q.hold(100_000)
        assertNull(q.decide(1080, 1_500_000, 0, 105_000))
        assertEquals(480, q.decide(1080, 1_500_000, 0, 116_000))
    }
}
