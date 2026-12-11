package it.micheledg.materialious.app.ui

import it.micheledg.materialious.R
import it.micheledg.materialious.network.FeedVideo

/** The chips above the subscriptions feed; the filter runs on the videos already loaded. */
enum class FeedFilter(val label: Int) {
    All(R.string.filter_all),
    Today(R.string.filter_today),
    Videos(R.string.filter_videos),
    Shorts(R.string.filter_shorts),
    Live(R.string.filter_live),
    ;

    /** [nowSeconds] is the clock in epoch seconds, a parameter so the rule is testable. */
    fun accepts(v: FeedVideo, nowSeconds: Long): Boolean = when (this) {
        All -> true
        Today -> v.published > 0 && nowSeconds - v.published < DAY_SECONDS
        Videos -> !v.isShort && !v.liveNow && !v.isUpcoming
        Shorts -> v.isShort
        Live -> v.liveNow || v.isUpcoming
    }

    companion object {
        private const val DAY_SECONDS = 24 * 60 * 60L
    }
}
