package it.micheledg.materialious.player.playback

import it.micheledg.materialious.sabr.SabrFormat

/** Smoothed download speed from the SABR answers: bytes over the time the request took. */
class ThroughputEstimator(private val alpha: Double = 0.3) {
    @Volatile
    var bitsPerSecond: Long = 0
        private set

    fun add(bytes: Long, durationMs: Long) {
        if (durationMs < 50 || bytes < 16 * 1024) return
        val sample = bytes * 8000.0 / durationMs
        bitsPerSecond = if (bitsPerSecond == 0L) sample.toLong() else (alpha * sample + (1 - alpha) * bitsPerSecond).toLong()
    }
}

/**
 * Picks the video height while the viewer has chosen "Auto". Steps down when the buffer runs low and
 * the network cannot carry the current format, steps up one rung at a time after the
 * buffer has been healthy for a while, so a switch (which refills the buffer) is rare.
 */
class AutoQuality(
    /** One format per height, best first. */
    private val ladder: List<SabrFormat>,
    private val maxHeight: Int = 1080,
    private val safety: Double = 0.75,
    private val lowBufferMs: Long = 8_000,
    private val upBufferMs: Long = 20_000,
    private val minGapDownMs: Long = 10_000,
    private val minGapUpMs: Long = 30_000,
    private val quietMs: Long = 15_000,
) {
    private var lastSwitchMs = Long.MIN_VALUE / 2
    private var heldAtMs = Long.MIN_VALUE / 2

    /** Playback is not steady (start, seek, rebuffer, format switch): the buffer reads empty for a reason that is not the network. */
    fun hold(nowMs: Long) {
        heldAtMs = nowMs
    }

    /** The height to switch to now, or null to stay. */
    fun decide(currentHeight: Int, bitsPerSecond: Long, bufferedAheadMs: Long, nowMs: Long): Int? {
        if (bitsPerSecond <= 0 || nowMs - heldAtMs < quietMs) return null
        val rungs = ladder.filter { it.height <= maxHeight }.sortedBy { it.height }
        if (rungs.size < 2) return null
        val current = rungs.indexOfFirst { it.height == currentHeight }.takeIf { it >= 0 } ?: return null
        val usable = bitsPerSecond * safety
        val fits = rungs.indexOfLast { it.bitrate <= usable }.coerceAtLeast(0)
        val since = nowMs - lastSwitchMs
        val target = when {
            // Only a low buffer steps down: a switch throws the buffer away and the refill is a stall, and the speed of
            // SABR answers is paced by the server, so on its own it reads lower than the network can carry.
            fits < current && bufferedAheadMs < lowBufferMs && since >= minGapDownMs -> fits
            fits > current && bufferedAheadMs >= upBufferMs && since >= minGapUpMs -> current + 1
            else -> return null
        }
        lastSwitchMs = nowMs
        heldAtMs = nowMs
        return rungs[target].height
    }
}
