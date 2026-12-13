package it.micheledg.materialious.data

/** One video the Home feed may show, from the subscription feed or from a recommendation. */
data class RankCandidate(
    val videoId: String,
    val channelId: String,
    /** Epoch seconds; 0 when the source does not say (every recommendation). */
    val publishedSeconds: Long = 0,
    val isShort: Boolean = false,
    /** Live now or upcoming. */
    val isLive: Boolean = false,
    val recommended: Boolean = false,
)

/** What the viewer already did, and chose to hide; all of it is device-local. */
data class RankSignals(
    /** Watched to at least 90%: dropped wherever they come from. */
    val watched: Set<String> = emptySet(),
    /** Anywhere in the history: dropped from the recommendations only (a started video of a subscription stays to resume). */
    val seen: Set<String> = emptySet(),
    val hiddenVideos: Set<String> = emptySet(),
    val hiddenChannels: Set<String> = emptySet(),
)

data class RankOptions(
    val halfLifeSeconds: Long = 3 * 24 * 3600L,
    /** The freshness given to a video whose age is unknown. */
    val unknownFreshness: Double = 0.35,
    /** Each further video of a channel already placed multiplies the score by this. */
    val repetitionPenalty: Double = 0.5,
    val channelCap: Int = 2,
    val capSlots: Int = 20,
    /** Every [recommendEvery]-th slot is a recommendation while any remain. */
    val recommendEvery: Int = 3,
    /** Live and upcoming videos kept in the whole list. */
    val maxLive: Int = 1,
    val allowShorts: Boolean = false,
)

/**
 * The order of the Home feed: a pure function of its input, so a test or a screenshot always sees the same list.
 *
 * Drops duplicates (the subscription copy wins), Shorts, hidden videos and channels, what was watched, and live
 * videos past [RankOptions.maxLive]. The rest are placed one slot at a time: the best score of the pool the slot
 * belongs to, where a score is freshness (half-life [RankOptions.halfLifeSeconds]) times
 * [RankOptions.repetitionPenalty] for every video of the same channel already placed. At most
 * [RankOptions.channelCap] videos of a channel fill the first [RankOptions.capSlots] slots and two in a row never
 * come from one channel; both rules give way, in that order, only when nothing else is left to place.
 * Ties go to the candidate that came first in the input.
 */
object HomeFeedRanker {
    fun rank(
        subscriptions: List<RankCandidate>,
        recommendations: List<RankCandidate>,
        nowSeconds: Long,
        signals: RankSignals = RankSignals(),
        options: RankOptions = RankOptions(),
    ): List<RankCandidate> {
        val taken = HashSet<String>()
        var live = 0
        fun admit(c: RankCandidate, recommended: Boolean): Boolean {
            if (c.videoId in signals.hiddenVideos || c.channelId in signals.hiddenChannels || c.videoId in signals.watched) return false
            if (c.isShort && !options.allowShorts) return false
            if (recommended && c.videoId in signals.seen) return false
            if (c.isLive && live >= options.maxLive) return false
            if (!taken.add(c.videoId)) return false
            if (c.isLive) live++
            return true
        }
        val subs = subscriptions.filter { admit(it, recommended = false) }.mapIndexed { i, c -> Scored(c, freshness(c, nowSeconds, options), i) }.toMutableList()
        val recs = recommendations.filter { admit(it, recommended = true) }.mapIndexed { i, c -> Scored(c.copy(recommended = true), freshness(c, nowSeconds, options), i) }.toMutableList()

        val placed = ArrayList<RankCandidate>(subs.size + recs.size)
        val perChannel = HashMap<String, Int>()
        while (subs.isNotEmpty() || recs.isNotEmpty()) {
            val slot = placed.size
            val wantsRecommendation = options.recommendEvery > 0 && slot % options.recommendEvery == options.recommendEvery - 1
            val pools = if (wantsRecommendation) listOf(recs, subs) else listOf(subs, recs)
            val last = placed.lastOrNull()?.channelId
            var picked: Pair<MutableList<Scored>, Scored>? = null
            // Strict first; then the no-repeat rule gives way, then the cap, then both.
            search@ for ((noRepeat, capped) in listOf(true to true, false to true, true to false, false to false)) {
                for (pool in pools) {
                    val best = pool.filter { s ->
                        val c = s.candidate.channelId
                        (!noRepeat || c != last) && (!capped || slot >= options.capSlots || (perChannel[c] ?: 0) < options.channelCap)
                    }.maxWithOrNull(compareBy<Scored> { it.score * Math.pow(options.repetitionPenalty, (perChannel[it.candidate.channelId] ?: 0).toDouble()) }.thenByDescending { it.order })
                    if (best != null) { picked = pool to best; break@search }
                }
            }
            val (pool, chosen) = picked ?: break
            pool.remove(chosen)
            placed += chosen.candidate
            perChannel.merge(chosen.candidate.channelId, 1, Int::plus)
        }
        return placed
    }

    /**
     * Keeps the first [keep] entries of [previous] where they are and lays the rest of [ranked] after them, so
     * a list that changes under the viewer's finger changes only below what is on screen.
     */
    fun keepingPrefix(previous: List<String>, keep: Int, ranked: List<String>): List<String> {
        val still = ranked.toHashSet()
        val head = previous.take(keep.coerceAtLeast(0)).filter { it in still }
        val headSet = head.toHashSet()
        return head + ranked.filterNot { it in headSet }
    }

    /** [order] is the place in the input of its own pool: the tie-break. */
    private class Scored(val candidate: RankCandidate, val score: Double, val order: Int)

    internal fun freshness(c: RankCandidate, nowSeconds: Long, o: RankOptions): Double {
        if (c.publishedSeconds <= 0) return o.unknownFreshness
        val age = (nowSeconds - c.publishedSeconds).coerceAtLeast(0)
        return Math.pow(0.5, age.toDouble() / o.halfLifeSeconds)
    }
}
