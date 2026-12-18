package it.micheledg.materialious.player.playback

/** The numbers that set how soon playback starts and how it recovers; `LoadTuningTest` models what they do. */
object LoadTuning {
    /**
     * Playback starts on a second of media: the first frame does not wait for a second segment. 500 ms
     * (v0.3.2) started it on a buffer one slow segment from empty, and the stall that followed refilled to
     * 4 s before it resumed.
     */
    const val START_MS = 1_000

    /** A stall refills to this much before it resumes: a short wait, kept rare by the 60 s read-ahead. */
    const val AFTER_REBUFFER_MS = 2_000

    /**
     * What the player assumes the network carries before it has measured a segment. The platform's own
     * table answers tens of Mbit/s on 5G, so the first segment was a 1080p one fetched through the
     * backend, slower than assumed; 3 Mbit/s starts at 480p and the ladder climbs once 10 s are buffered.
     */
    const val INITIAL_BITRATE = 3_000_000L
}
