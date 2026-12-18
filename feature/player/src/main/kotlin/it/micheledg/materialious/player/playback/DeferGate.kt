package it.micheledg.materialious.player.playback

/**
 * Decides when work that the first frame does not need (storyboards, SponsorBlock, the web player
 * response) may start. Right after the first frame the buffer holds a segment or two and the next one is
 * still on the wire; a burst of requests and JSON then shares the connection and the CPU with it and
 * the buffer runs dry. The gate opens once the player holds [steadyAheadMs] ahead of the playhead, or
 * [afterFrameCapMs] after the first frame, or [startCapMs] after the start if no frame comes. Pure, so
 * the rule is unit tested.
 */
class DeferGate(
    private val clock: () -> Long = System::currentTimeMillis,
    private val steadyAheadMs: Long = 8_000,
    private val afterFrameCapMs: Long = 10_000,
    private val startCapMs: Long = 15_000,
) {
    private var startedAt = 0L
    private var frameAt = 0L

    fun begin() { startedAt = clock(); frameAt = 0 }

    fun onFirstFrame() { if (frameAt == 0L) frameAt = clock() }

    fun isOpen(aheadMs: Long): Boolean {
        val now = clock()
        return if (frameAt > 0) aheadMs >= steadyAheadMs || now - frameAt >= afterFrameCapMs else now - startedAt >= startCapMs
    }
}
