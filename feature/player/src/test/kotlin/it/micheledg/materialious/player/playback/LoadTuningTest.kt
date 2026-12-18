package it.micheledg.materialious.player.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A model of the first 60 s of a plain DASH playback, not a device run: 5 s chunks fetched one after
 * another (a request round trip, then the bytes at the link's rate), a ladder that picks the best rung
 * under 70 % of the bandwidth estimate, and a player that starts and resumes on the buffer thresholds.
 * It shows how the numbers in [LoadTuning] move the first stall; the device log (`Startup` tag) has the
 * real ones.
 */
class LoadTuningTest {
    private class Result(val startMs: Long, val stalls: Int, val stalledMs: Long, val heights: List<Int>)

    private val ladder = listOf(240 to 400_000L, 360 to 700_000L, 480 to 1_200_000L, 720 to 2_800_000L, 1080 to 5_000_000L)
    private val audioBps = 130_000L

    /** [link]: bits per second at a time in ms. */
    private fun simulate(startMs: Int, afterRebufferMs: Int, initialEstimate: Long, rttMs: Int, link: (Long) -> Long, horizonMs: Long = 60_000): Result {
        val chunkMs = 5_000
        var estimate = initialEstimate
        var loadedMs = 0L
        var playedMs = 0L
        var playing = false
        var started = -1L
        var stalls = 0
        var stalledMs = 0L
        var stalledNow = false
        val heights = ArrayList<Int>()
        var remainingBits = 0.0
        var rttLeft = 0
        var downloadStart = 0L
        var chunkBits = 0.0
        var downloading = false
        var t = 0L
        // Manifest index: two round trips before the first chunk.
        var gap = 2 * rttMs
        while (t < horizonMs) {
            if (!downloading && loadedMs - playedMs < 60_000) {
                if (gap > 0) gap -= 10 else {
                    val rung = ladder.lastOrNull { it.second <= estimate * 0.7 } ?: ladder.first()
                    heights += rung.first
                    chunkBits = (rung.second + audioBps) * chunkMs / 1000.0
                    remainingBits = chunkBits; rttLeft = rttMs; downloadStart = t; downloading = true
                }
            }
            if (downloading) {
                if (rttLeft > 0) rttLeft -= 10 else {
                    remainingBits -= link(t) * 0.010
                    if (remainingBits <= 0) {
                        downloading = false
                        loadedMs += chunkMs
                        estimate = (chunkBits / ((t - downloadStart) / 1000.0)).toLong()
                    }
                }
            }
            val ahead = loadedMs - playedMs
            if (!playing) {
                val need = if (started < 0) startMs else afterRebufferMs
                if (ahead >= need) {
                    playing = true
                    if (started < 0) started = t
                    if (stalledNow) stalledNow = false
                }
                if (started >= 0 && !playing) stalledMs += 10
            } else {
                playedMs += 10
                if (loadedMs - playedMs <= 0) { playing = false; stalls++; stalledNow = true }
            }
            t += 10
        }
        return Result(started, stalls, stalledMs, heights)
    }

    /** 8 Mbit/s for the first 3 s, then what the proxy and the origin sustain: 3 Mbit/s. */
    private val burstThenSteady: (Long) -> Long = { if (it < 3_000) 8_000_000 else 3_000_000 }

    @Test fun `a first rung picked on a high estimate starts late, the tuned one starts sooner`() {
        val old = simulate(500, 4_000, 20_000_000, 300, burstThenSteady)
        val tuned = simulate(LoadTuning.START_MS, LoadTuning.AFTER_REBUFFER_MS, LoadTuning.INITIAL_BITRATE, 300, burstThenSteady)
        println("old   : start=${old.startMs} ms stalls=${old.stalls} stalled=${old.stalledMs} ms rungs=${old.heights.take(8)}")
        println("tuned : start=${tuned.startMs} ms stalls=${tuned.stalls} stalled=${tuned.stalledMs} ms rungs=${tuned.heights.take(8)}")
        assertTrue("tuned starts sooner: ${tuned.startMs} vs ${old.startMs} ms", tuned.startMs < old.startMs)
        assertTrue(tuned.stalls <= old.stalls && tuned.stalledMs <= old.stalledMs)
    }

    @Test fun `a slow chunk after the start costs the refill threshold only when chunks are shorter than it`() {
        // 5 s chunks: the resume threshold is met by one chunk, so 4 s and 2 s resume together.
        val a = simulate(1_000, 4_000, 3_000_000, 300, burstThenSteady)
        val b = simulate(1_000, 2_000, 3_000_000, 300, burstThenSteady)
        assertEquals(a.stalledMs, b.stalledMs)
    }

    @Test fun `a gate is closed until a buffer is ahead`() {
        var now = 0L
        val gate = DeferGate({ now }, steadyAheadMs = 8_000, afterFrameCapMs = 10_000, startCapMs = 15_000)
        gate.begin()
        now = 1_000; gate.onFirstFrame()
        assertFalse(gate.isOpen(2_000))
        now = 3_000
        assertFalse(gate.isOpen(5_000))
        assertTrue(gate.isOpen(8_000))
        now = 11_000
        assertTrue("the cap after the first frame opens it", gate.isOpen(0))
    }

    @Test fun `a gate with no first frame opens at the start cap`() {
        var now = 0L
        val gate = DeferGate({ now }, startCapMs = 15_000)
        gate.begin()
        now = 14_000
        assertFalse(gate.isOpen(30_000))
        now = 15_000
        assertTrue(gate.isOpen(0))
    }
}
