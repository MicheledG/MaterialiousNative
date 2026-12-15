package it.micheledg.materialious.app.ui

import it.micheledg.materialious.R
import it.micheledg.materialious.network.FeedVideo

/** The chips above the subscriptions feed; the filter runs on the videos already loaded. */
enum class FeedFilter(val label: Int) {
    All(R.string.filter_all),
    Today(R.string.filter_today),
    Continue(R.string.filter_continue),
    Unwatched(R.string.filter_unwatched),
    Videos(R.string.filter_videos),
    Shorts(R.string.filter_shorts),
    Live(R.string.filter_live),
    ;

    /** True for the chips that need to know how much of each video was watched. */
    val needsProgress: Boolean get() = this == Continue || this == Unwatched

    /**
     * [nowSeconds] is the clock in epoch seconds, a parameter so the rule is testable; [watched] is the fraction of the
     * video already watched (0 when the history does not know it).
     */
    fun accepts(v: FeedVideo, nowSeconds: Long, watched: Float = 0f): Boolean = when (this) {
        All -> true
        Continue -> !v.isShort && !v.liveNow && !v.isUpcoming && watched >= STARTED && watched < FINISHED
        Unwatched -> !v.isShort && !v.liveNow && !v.isUpcoming && watched < STARTED
        Today -> v.published > 0 && nowSeconds - v.published < DAY_SECONDS
        Videos -> !v.isShort && !v.liveNow && !v.isUpcoming
        Shorts -> v.isShort
        Live -> v.liveNow || v.isUpcoming
    }

    companion object {
        private const val DAY_SECONDS = 24 * 60 * 60L

        /** Below this a video counts as not started; from [FINISHED] on it counts as seen to the end. */
        const val STARTED = 0.05f
        const val FINISHED = 0.9f
    }
}
