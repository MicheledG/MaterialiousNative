package it.micheledg.materialious.player.ui

/** Which half of the video a double tap landed on. */
enum class Side { BACK, FORWARD }

/**
 * Double-tap seeking as the YouTube app does it: the first double tap jumps one step, and every tap on
 * the same side within [windowMs] of the last one jumps another and adds to the number shown (10, 20,
 * 30 seconds). A tap on the other side, or after the window, starts again.
 */
class SeekAccumulator(private val stepSeconds: Int = 10, private val windowMs: Long = 1_000) {
    private var side: Side? = null
    private var count = 0
    private var lastAtMs = Long.MIN_VALUE

    /** True while another tap counts as one more jump instead of showing the controls. */
    fun isActive(nowMs: Long): Boolean = side != null && nowMs - lastAtMs <= windowMs

    /** Registers a jump; returns the total seconds jumped in this run. */
    fun add(side: Side, nowMs: Long): Int {
        if (this.side != side || !isActive(nowMs)) count = 0
        this.side = side
        count++
        lastAtMs = nowMs
        return count * stepSeconds
    }

    fun reset() {
        side = null
        count = 0
    }

    /** The signed seek in milliseconds of one step on [side]. */
    fun stepMs(side: Side): Long = (if (side == Side.BACK) -stepSeconds else stepSeconds) * 1_000L
}
