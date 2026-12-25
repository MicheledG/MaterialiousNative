package it.micheledg.materialious.feed

import it.micheledg.materialious.feed.FeedConstants.DAY_MS
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/** Where a candidate came from. The enum order is the duplicate precedence. */
enum class Source(val wire: String) {
    Subscription("subscription"), TakeoutChannel("takeoutChannel"), RelatedRecent("relatedRecent"),
    RelatedLiked("relatedLiked"), Trending("trending"), Popular("popular");

    val isDiscover: Boolean get() = this != Subscription && this != TakeoutChannel

    companion object {
        fun of(wire: String): Source = entries.first { it.wire == wire }
    }
}

data class Candidate(
    val videoId: String,
    val title: String,
    val channelId: String,
    /** ms since epoch, null when unknown. */
    val publishedMs: Long?,
    val lengthSeconds: Int = 0,
    val isLive: Boolean = false,
    val isShort: Boolean = false,
    val source: Source,
    /** The watched or liked video a related candidate came from. */
    val seedVideoId: String? = null,
    /** How many watched videos lead to it. */
    val seedCount: Int = 1,
    val keywords: List<String> = emptyList(),
    /** Views (viewers, for a live); null when the list does not say. */
    val viewCount: Long? = null,
)

data class RankOptions(
    val now: Long,
    /** Ids of the channels the viewer is subscribed to: their videos are never held to the discovery floor. */
    val subscribed: Set<String> = emptySet(),
    val limit: Int = FeedConstants.DEFAULT_LIMIT,
    /** Show only this group's channels. */
    val groupId: String? = null,
    /** videoId to fraction watched in [0, 1]. */
    val progress: Map<String, Double> = emptyMap(),
    /** videoId to times its card was shown without being opened. */
    val seen: Map<String, Int> = emptyMap(),
    /** videoId to title of the watched videos, to compare a related video with the one it came from. */
    val titles: Map<String, String> = emptyMap(),
    /** The viewer picked this list (a topic, a group): its videos need no further reason to be in it. */
    val asked: Boolean = false,
    /** Overrides the profile's discovery value. */
    val discovery: Int? = null,
)

enum class Pool(val wire: String) { Main("main"), Explore("explore") }

data class RankedItem(val videoId: String, val channelId: String, val score: Double, val reason: String, val pool: Pool)

internal class Scored(val c: Candidate, val rel: Double, var relN: Double, tokens: List<String>, val reason: String, val pool: Pool) {
    val tokens: Set<String> = tokens.toSet()

    /** The likeness to the closest video already placed. */
    var maxSim = 0.0
}

/** A followed channel as the order sees it. [latestMs]: its newest known upload, null when unknown; [unseen]: the dot in the strip. */
data class OrderChannel(val id: String, val name: String, val latestMs: Long?, val unseen: Boolean)

/** How the subscribed channels are ordered; [wire] is the `subscriptionsOrder` value the account stores. */
enum class ChannelOrderMode(val wire: String) {
    Relevant("relevant"), New("new"), Name("name");

    companion object {
        fun of(wire: String?): ChannelOrderMode = entries.firstOrNull { it.wire == wire?.trim()?.trim('"') } ?: Relevant
    }
}

object Ranker {
    private fun textOf(c: Candidate) = (listOf(c.title) + c.keywords).joinToString(" ")

    private val TITLE_SPACE = Regex("[ \\t\\n\\r\\u00A0]+")
    private val HASHTAG = Regex("^#[\\p{L}\\p{N}]")

    /** A title that is mostly hashtags: at least SPAM_HASHTAGS_MIN of them, or more than SPAM_HASHTAG_SHARE of its words. */
    fun isHashtagSpam(title: String): Boolean {
        val parts = title.split(TITLE_SPACE).filter { it.isNotEmpty() }
        val tags = parts.count { HASHTAG.containsMatchIn(it) }
        return tags >= FeedConstants.SPAM_HASHTAGS_MIN || (parts.isNotEmpty() && tags.toDouble() / parts.size > FeedConstants.SPAM_HASHTAG_SHARE)
    }

    /** A channel the viewer knows: in the Takeout, or set to More often. Subscriptions come from the options. */
    fun isKnownChannel(profile: Profile, channelId: String): Boolean =
        profile.channels[channelId]?.containsKey(FeedConstants.TAKEOUT_DEVICE) == true || Profiles.priorityOf(profile, channelId) == Priority.More

    /**
     * What a video of a channel the viewer neither follows nor knows must clear to reach Home: no live or premiere, at least
     * DISCOVERY_MIN_VIEWS views, DISCOVERY_FRESH_MIN_VIEWS in its first day, no hashtag spam.
     */
    fun failsDiscoveryFloor(c: Candidate, now: Long): Boolean {
        if (c.isLive) return true
        val views = c.viewCount
        if (views == null || views < FeedConstants.DISCOVERY_MIN_VIEWS) return true
        val published = c.publishedMs
        if (published != null && now - published < FeedConstants.DISCOVERY_FRESH_MS && views < FeedConstants.DISCOVERY_FRESH_MIN_VIEWS) return true
        return isHashtagSpam(c.title)
    }

    /**
     * Hard filters and duplicate collapse. Output order is the input order. [onDrop] hears each dropped candidate with
     * the reason (duplicate, short, hiddenVideo, hiddenChannel, never, watched, group, floor, blocked); it changes nothing.
     */
    fun filter(
        candidates: List<Candidate>, profile: Profile, progress: Map<String, Double>, groupId: String?,
        now: Long, subscribed: Set<String> = emptySet(),
        onDrop: ((Candidate, String) -> Unit)? = null,
    ): List<Candidate> {
        val block = Profiles.activePhrases(profile, PhraseKind.Block)
        val group = groupId?.let { id -> Profiles.activeGroups(profile).firstOrNull { it.id == id } }
        val groupSet = group?.channelIds?.toSet()

        val best = HashMap<String, Candidate>()
        for (c in candidates) {
            val cur = best[c.videoId]
            if (cur == null || c.source.ordinal < cur.source.ordinal) best[c.videoId] = c
        }
        val out = ArrayList<Candidate>()
        val seen = HashSet<String>()
        for (c in candidates) {
            if (best[c.videoId] !== c || !seen.add(c.videoId)) { onDrop?.invoke(c, "duplicate"); continue }
            if (c.isShort) { onDrop?.invoke(c, "short"); continue }
            if (Profiles.isHidden(profile, HiddenKind.Videos, c.videoId)) { onDrop?.invoke(c, "hiddenVideo"); continue }
            if (Profiles.isHidden(profile, HiddenKind.Channels, c.channelId)) { onDrop?.invoke(c, "hiddenChannel"); continue }
            if (Profiles.priorityOf(profile, c.channelId) == Priority.Never) { onDrop?.invoke(c, "never"); continue }
            if ((progress[c.videoId] ?: 0.0) >= FeedConstants.WATCHED_DROP) { onDrop?.invoke(c, "watched"); continue }
            if (groupSet != null && c.channelId !in groupSet) { onDrop?.invoke(c, "group"); continue }
            if (c.source.isDiscover && c.channelId !in subscribed && !isKnownChannel(profile, c.channelId) && failsDiscoveryFloor(c, now)) { onDrop?.invoke(c, "floor"); continue }
            if (block.isNotEmpty()) {
                val text = Topics.words(textOf(c)).joinToString(" ")
                if (block.any { Topics.containsPhrase(text, it) }) { onDrop?.invoke(c, "blocked"); continue }
            }
            out.add(c)
        }
        return out
    }

    private fun freshnessOf(publishedMs: Long?, now: Long): Double {
        val published = publishedMs ?: return FeedConstants.FRESHNESS_UNKNOWN
        val ageDays = max(0L, now - published).toDouble() / DAY_MS
        return max(FeedConstants.FRESHNESS_FLOOR, 0.5.pow(ageDays / FeedConstants.FRESHNESS_HALF_LIFE_DAYS))
    }

    /** A followed channel's upload is news and fades in days; a suggestion fades in months. */
    private fun freshness(c: Candidate, now: Long, outside: Boolean): Double {
        val published = c.publishedMs
        if (!outside || published == null) return freshnessOf(published, now)
        val ageDays = max(0L, now - published).toDouble() / DAY_MS
        return max(FeedConstants.DISCOVER_FRESHNESS_FLOOR, 0.5.pow(ageDays / FeedConstants.DISCOVER_HALF_LIFE_DAYS))
    }

    /** Click-through factor of a channel against the profile mean, clamped. */
    private fun ctrFactorOf(view: ChannelView, mean: Double): Double {
        val ctr = (view.clk + FeedConstants.CTR_PRIOR_CLICKS) / (view.imp + FeedConstants.CTR_PRIOR_IMPRESSIONS)
        return min(FeedConstants.CTR_FACTOR_MAX, max(FeedConstants.CTR_FACTOR_MIN, ctr / mean))
    }

    /**
     * The subscribed channels in display order (docs/subscriptions-order.md in the web fork). Pure: [now] is an input,
     * the profile is read only through the views the Home ranker uses.
     */
    fun orderChannels(channels: List<OrderChannel>, profile: Profile, now: Long, mode: ChannelOrderMode): List<String> {
        fun latest(c: OrderChannel) = c.latestMs ?: -1L
        // String.compareTo is by UTF-16 code unit, like the TypeScript engine's comparison.
        val byName = Comparator<OrderChannel> { a, b ->
            Topics.fold(a.name).compareTo(Topics.fold(b.name)).takeIf { it != 0 } ?: a.name.compareTo(b.name).takeIf { it != 0 } ?: a.id.compareTo(b.id)
        }
        val byLatest = Comparator<OrderChannel> { a, b -> latest(b).compareTo(latest(a)).takeIf { it != 0 } ?: byName.compare(a, b) }
        when (mode) {
            ChannelOrderMode.Name -> return channels.sortedWith(byName).map { it.id }
            ChannelOrderMode.New -> return channels.sortedWith(compareByDescending<OrderChannel> { it.unseen }.then(byLatest)).map { it.id }
            ChannelOrderMode.Relevant -> Unit
        }
        val mean = Profiles.meanCtr(profile, now)
        class Ranked(val c: OrderChannel, val tier: Int, val score: Double)
        val scored = channels.map { c ->
            val view = Profiles.channelView(profile, c.id, now)
            val boost = if (c.unseen) FeedConstants.SUBS_UNSEEN_BOOST * freshnessOf(c.latestMs, now) else 0.0
            Ranked(c, Profiles.priorityOf(profile, c.id).ordinal, Maths.round6(Profiles.affinityNorm(view) * ctrFactorOf(view, mean) + boost))
        }
        return scored.sortedWith(compareBy<Ranked> { it.tier }.thenByDescending { it.score }.thenComparator { a, b -> byLatest.compare(a.c, b.c) }).map { it.c.id }
    }

    /** The evidence a video from outside the subscriptions needs at a discovery setting. */
    fun evidenceBar(discovery: Int): Double =
        Maths.round6(FeedConstants.EVIDENCE_MIN * min(1.0, (100 - discovery).toDouble() / (100 - FeedConstants.DISCOVERY_DEFAULT)))

    /** How much a related video's title has to do with the watched one's: telling words in common. */
    private fun seedEvidence(tokens: List<String>, seedTokens: Set<String>): Double =
        when (tokens.count { ' ' !in it && it in seedTokens && !Topics.isWeakTopic(it) }) {
            0 -> 0.0
            1 -> FeedConstants.EVIDENCE_SEED_ONE
            else -> FeedConstants.EVIDENCE_SEED_TWO
        }

    /**
     * Relevance of every candidate that survived the filters. A video from outside the subscriptions needs a reason of
     * its own (a channel the viewer watches, their topics, the watched video it is related to); without one it is left out.
     */
    internal fun score(candidates: List<Candidate>, profile: Profile, opts: RankOptions): List<Scored> {
        val now = opts.now
        val bar = evidenceBar(opts.discovery ?: Profiles.discoveryOf(profile))
        val bigrams = Signals.knownBigrams(profile)
        val weights = Profiles.topicWeights(profile, now)
        var wmax = 0.0
        for ((t, w) in weights) if (!Topics.isWeakTopic(t)) wmax = max(wmax, w)
        val follow = Profiles.activePhrases(profile, PhraseKind.Follow)
        val mean = Profiles.meanCtr(profile, now)
        val tokenLists = candidates.map { Topics.tokenize(textOf(it), bigrams) }
        val idf = Topics.idfTable(tokenLists)
        val seedTokens = HashMap<String, Set<String>>()

        return candidates.mapIndexedNotNull { i, c ->
            val tokens = tokenLists[i]
            val view = Profiles.channelView(profile, c.channelId, now)
            val outside = c.source != Source.Subscription && c.channelId !in opts.subscribed
            val ctrFactor = ctrFactorOf(view, mean)

            var s = 0.0
            var topToken = ""
            var topVal = 0.0
            if (wmax > 0) {
                for (t in tokens.sorted()) {
                    val w = weights[t] ?: continue
                    if (w == 0.0 || Topics.isWeakTopic(t)) continue
                    val v = sqrt(w / wmax) * idf(t)
                    s += v
                    if (v > topVal) { topVal = v; topToken = t }
                }
            }
            val topicSim = s / (s + FeedConstants.TOPIC_SIM_SATURATION)
            val topicBoost = 1 + FeedConstants.TOPIC_BOOST_MAX * topicSim

            val text = Topics.words(textOf(c)).joinToString(" ")
            val followed = follow.firstOrNull { Topics.containsPhrase(text, it) }
            var interest = Profiles.affinityNorm(view)
            if (outside) {
                val published = c.publishedMs
                if (c.source == Source.TakeoutChannel && published != null && now - published > FeedConstants.TAKEOUT_MAX_AGE_DAYS * DAY_MS) return@mapIndexedNotNull null
                val seed = c.seedVideoId
                val shared = if (seed == null) 0.0 else seedEvidence(tokens, seedTokens.getOrPut(seed) { Topics.tokenize(opts.titles[seed].orEmpty()).toSet() })
                interest = maxOf(interest, FeedConstants.EVIDENCE_TOPIC * topicSim, shared, if (c.seedCount > 1) FeedConstants.EVIDENCE_SEEDS else 0.0)
                val asked = opts.asked || followed != null || Profiles.priorityOf(profile, c.channelId) == Priority.More
                if (interest < bar && !asked) return@mapIndexedNotNull null
            }
            val affinity = FeedConstants.affinityBase(if (outside) c.source else Source.Subscription) + FeedConstants.AFFINITY_SCALE * interest
            val shownTimes = max(0, (opts.seen[c.videoId] ?: 0) - FeedConstants.SEEN_FREE)
            val rel = Maths.round6(
                affinity * ctrFactor * topicBoost * freshness(c, now, outside) * FeedConstants.SEEN_FACTOR.pow(shownTimes) *
                    FeedConstants.priorityFactor(Profiles.priorityOf(profile, c.channelId)) *
                    (if (followed != null) FeedConstants.FOLLOW_TOPIC_FACTOR else 1.0) *
                    FeedConstants.sourceBoost(if (outside) c.source else Source.Subscription),
            )

            val reason = when {
                followed != null -> "followTopic:$followed"
                c.source.isDiscover && c.seedVideoId == null && topicSim >= FeedConstants.TOPIC_REASON_MIN_SIM && topToken != "" -> "topic:$topToken"
                c.source == Source.Subscription -> "subscribed"
                c.source == Source.TakeoutChannel -> "takeoutChannel"
                c.source == Source.Trending -> "trending"
                c.source == Source.Popular -> "explore"
                else -> if (c.seedVideoId != null) "because:${c.seedVideoId}" else "explore"
            }
            Scored(c, rel, 0.0, tokens, reason, if (outside) Pool.Explore else Pool.Main)
        }
    }

    private fun byRel(a: Scored, b: Scored): Int {
        val d = b.rel - a.rel
        return if (d != 0.0) (if (d < 0) -1 else 1) else a.c.videoId.compareTo(b.c.videoId)
    }

    private fun normalize(pool: List<Scored>) {
        val maxRel = if (pool.isNotEmpty()) pool[0].rel else 0.0
        for (s in pool) s.relN = if (maxRel > 0) s.rel / maxRel else 0.0
    }

    fun mmrLambda(discovery: Int): Double = Maths.round6(FeedConstants.MMR_LAMBDA_MAX - FeedConstants.MMR_LAMBDA_PER_POINT * discovery)

    /** Integer Bresenham: does slot [i] (0-based) go to the explore pool? */
    fun exploreSlot(i: Int, discovery: Int): Boolean {
        val p = discovery.toLong() * FeedConstants.DISCOVERY_PERMILLE_PER_POINT
        return Math.floorDiv((i + 1) * p, 1000L) > Math.floorDiv(i * p, 1000L)
    }

    fun rank(candidates: List<Candidate>, profile: Profile, opts: RankOptions): List<RankedItem> {
        val now = opts.now
        val discovery = (opts.discovery ?: Profiles.discoveryOf(profile)).coerceIn(0, 100)
        val limit = opts.limit
        val lambda = mmrLambda(discovery)

        val all = score(filter(candidates, profile, opts.progress, opts.groupId, now, opts.subscribed), profile, opts.copy(discovery = discovery))
            .sortedWith(::byRel).take(FeedConstants.CANDIDATE_CAP)
        var main = all.filter { it.pool == Pool.Main }.toMutableList()
        val explore = (if (discovery == 0) emptyList() else all.filter { it.pool == Pool.Explore }).toMutableList()
        if (discovery == 0 && main.isEmpty()) main = all.toMutableList()
        normalize(main)
        normalize(explore)

        val selected = ArrayList<Scored>()
        val perChannel = HashMap<String, Int>()
        var live = 0

        fun eligible(s: Scored, relax: Int, i: Int): Boolean {
            if (s.c.isLive && live >= FeedConstants.MAX_LIVE) return false
            if (s.pool == Pool.Explore && (perChannel[s.c.channelId] ?: 0) >= FeedConstants.OUTSIDE_CHANNEL_MAX) return false
            if (relax < 1 && selected.isNotEmpty() && selected.last().c.channelId == s.c.channelId) return false
            if (relax < 2 && i < FeedConstants.CHANNEL_CAP_WINDOW && (perChannel[s.c.channelId] ?: 0) >= FeedConstants.CHANNEL_CAP) return false
            return true
        }

        fun pick(pool: List<Scored>, relax: Int, i: Int): Scored? {
            var best: Scored? = null
            var bestVal = 0.0
            for (s in pool) {
                if (!eligible(s, relax, i)) continue
                val v = Maths.round6(lambda * s.relN - (1 - lambda) * s.maxSim)
                if (best == null || v > bestVal || (v == bestVal && byRel(s, best) < 0)) {
                    best = s
                    bestVal = v
                }
            }
            return best
        }

        for (i in 0 until limit) {
            val order = if (exploreSlot(i, discovery)) listOf(explore, main) else listOf(main, explore)
            var chosen: Scored? = null
            var from: MutableList<Scored>? = null
            var relax = 0
            // Inside the cap window the per-channel cap is never relaxed: a shorter list beats breaking it.
            val passes = if (i < FeedConstants.CHANNEL_CAP_WINDOW) 2 else 3
            while (relax < passes && chosen == null) {
                for (pool in order) {
                    val s = pick(pool, relax, i)
                    if (s != null) { chosen = s; from = pool; break }
                }
                relax++
            }
            if (chosen == null || from == null) break
            from.remove(chosen)
            selected.add(chosen)
            // Each video is compared once with each placed one: doing it again for every slot took seconds on a phone.
            for (pool in order) for (s in pool) {
                val sim = if (s.c.channelId == chosen.c.channelId) 1.0 else Topics.jaccard(s.tokens, chosen.tokens)
                if (sim > s.maxSim) s.maxSim = sim
            }
            perChannel[chosen.c.channelId] = (perChannel[chosen.c.channelId] ?: 0) + 1
            if (chosen.c.isLive) live++
        }
        return selected.map { RankedItem(it.c.videoId, it.c.channelId, it.rel, it.reason, it.pool) }
    }
}
