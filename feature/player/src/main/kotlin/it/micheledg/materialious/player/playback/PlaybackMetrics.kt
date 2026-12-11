package it.micheledg.materialious.player.playback

/**
 * Counts what a viewer feels of one playback: how long it took to show the first frame and how often
 * and how long playback stopped to buffer after it had started (a seek is not a stall). Pure, so the
 * counting is unit tested; the controller feeds it player events and logs [summary].
 */
class PlaybackMetrics(private val clock: () -> Long = System::currentTimeMillis) {
    private var requestedAt = 0L
    private var firstFrameAt = 0L
    private var stalledSince = 0L
    private var seeking = false

    var stalls = 0
        private set
    var stallMs = 0L
        private set
    val startMs: Long get() = if (firstFrameAt > 0) firstFrameAt - requestedAt else -1

    /** The viewer asked for a video: the start time counts from here. */
    fun requested() {
        requestedAt = clock(); firstFrameAt = 0; stalledSince = 0; stalls = 0; stallMs = 0; seeking = false
    }

    fun firstFrame() {
        if (firstFrameAt == 0L && requestedAt > 0) firstFrameAt = clock()
    }

    /** A seek or a quality switch: the buffering that follows is not a stall. */
    fun seekStarted() {
        seeking = true
        endStall()
    }

    /** The player's state moved to buffering ([buffering]) or out of it, while it wants to play. */
    fun onBuffering(buffering: Boolean, wantsToPlay: Boolean) {
        if (buffering) {
            if (firstFrameAt > 0 && wantsToPlay && !seeking && stalledSince == 0L) { stalls++; stalledSince = clock() }
        } else {
            seeking = false
            endStall()
        }
    }

    private fun endStall() {
        if (stalledSince > 0) { stallMs += clock() - stalledSince; stalledSince = 0 }
    }

    fun summary(): String {
        val open = if (stalledSince > 0) clock() - stalledSince else 0
        return "metrics: start=${startMs} ms stalls=$stalls stalled=${stallMs + open} ms"
    }
}
