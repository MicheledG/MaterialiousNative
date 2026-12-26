package it.micheledg.materialious.feed

import it.micheledg.materialious.feed.FeedConstants.DAY_MS

data class PartialWatch(
    val videoId: String, val title: String, val channelId: String, val progress: Double,
    val watchedSeconds: Double, val remainingSeconds: Double, val at: Long,
) {
    /** Started enough to go back to, and not finished. */
    val toContinue: Boolean
        get() = (progress >= FeedConstants.CONTINUE_MIN || watchedSeconds >= FeedConstants.CONTINUE_MIN_SECONDS) &&
            (progress < FeedConstants.CONTINUE_MAX || remainingSeconds >= FeedConstants.CONTINUE_END_SECONDS)
}
data class RecentWatch(val videoId: String, val title: String, val channelId: String, val at: Long, val completion: Double)

data class FeedContext(
    val now: Long,
    val limit: Int = FeedConstants.DEFAULT_LIMIT,
    val groupId: String? = null,
    /** A topic chip: only candidates carrying this topic token, ranked as a group is. */
    val topic: String? = null,
    val progress: Map<String, Double> = emptyMap(),
    val discovery: Int? = null,
    val partial: List<PartialWatch> = emptyList(),
    val recentWatches: List<RecentWatch> = emptyList(),
    /** Ids of the subscribed channels: their videos are exempt from the discovery floor. */
    val subscribed: Set<String> = emptySet(),
    /** videoId to times its card was shown on this device without being opened. */
    val seen: Map<String, Int> = emptyMap(),
    /** videoId to title of the watched videos. */
    val titles: Map<String, String> = emptyMap(),
)

data class ShelfItem(val videoId: String, val channelId: String, val reason: String, val score: Double)

sealed interface Section {
    val items: List<ShelfItem>

    data class Continue(override val items: List<ShelfItem>) : Section
    data class ForYou(override val items: List<ShelfItem>) : Section
    data class Group(val groupId: String, override val items: List<ShelfItem>) : Section
    data class Because(val seedVideoId: String, val seedTitle: String, override val items: List<ShelfItem>) : Section
    data class Digest(val channelId: String, override val items: List<ShelfItem>) : Section
    data class Explore(override val items: List<ShelfItem>) : Section
}

object Shelves {
    private fun toItem(r: RankedItem) = ShelfItem(r.videoId, r.channelId, r.reason, r.score)

    private fun options(ctx: FeedContext, discovery: Int) =
        RankOptions(
            now = ctx.now, subscribed = ctx.subscribed, limit = ctx.limit, groupId = ctx.groupId, progress = ctx.progress,
            seen = ctx.seen, titles = ctx.titles, discovery = discovery,
        )

    fun build(candidates: List<Candidate>, profile: Profile, ctx: FeedContext): List<Section> {
        val now = ctx.now
        val discovery = ctx.discovery ?: Profiles.discoveryOf(profile)
        val sections = ArrayList<Section>()
        val group = ctx.groupId?.let { id -> Profiles.activeGroups(profile).firstOrNull { it.id == id } }
        val groupSet = group?.channelIds?.toSet()

        // A topic chip asks for that topic alone.
        val continueItems = (if (ctx.topic != null) emptyList() else ctx.partial)
            .filter {
                it.toContinue &&
                    Profiles.priorityOf(profile, it.channelId) != Priority.Never &&
                    !Profiles.isHidden(profile, HiddenKind.Videos, it.videoId) &&
                    !Profiles.isHidden(profile, HiddenKind.Channels, it.channelId) && (groupSet == null || it.channelId in groupSet)
            }
            .sortedWith { a, b -> if (a.at != b.at) b.at.compareTo(a.at) else a.videoId.compareTo(b.videoId) }
            .take(FeedConstants.CONTINUE_LIMIT)
            .map { ShelfItem(it.videoId, it.channelId, "continue", 0.0) }
        if (continueItems.isNotEmpty()) sections.add(Section.Continue(continueItems))
        val continueIds = continueItems.map { it.videoId }.toSet()
        var pool = candidates.filter { it.videoId !in continueIds }

        if (ctx.topic != null) {
            val topical = pool.filter { Chips.matches(it, ctx.topic, profile) }
            sections.add(Section.Group("topic:${ctx.topic}", Ranker.rank(topical, profile, options(ctx, discovery).copy(asked = true)).map(::toItem)))
            return sections
        }

        if (group != null && ctx.groupId != null) {
            sections.add(Section.Group(ctx.groupId, Ranker.rank(pool, profile, options(ctx, discovery).copy(asked = true)).map(::toItem)))
            return sections
        }

        // Digest: a prolific channel the user rarely clicks becomes one shelf.
        val kept = Ranker.filter(pool, profile, ctx.progress, ctx.groupId, ctx.now, ctx.subscribed)
        val mean = Profiles.meanCtr(profile, now)
        val recent = LinkedHashMap<String, MutableList<Candidate>>()
        for (c in kept) {
            // A shelf of its own is for a channel the viewer follows.
            if (c.source != Source.Subscription && c.channelId !in ctx.subscribed) continue
            val p = c.publishedMs ?: continue
            if (p > now || now - p > FeedConstants.DIGEST_WINDOW_DAYS * DAY_MS) continue
            recent.getOrPut(c.channelId) { ArrayList() }.add(c)
        }
        class Qualified(val channelId: String, val list: List<Candidate>)
        val qualified = ArrayList<Qualified>()
        for (channelId in recent.keys.sorted()) {
            val list = recent.getValue(channelId)
            if (list.size < FeedConstants.DIGEST_MIN_UPLOADS) continue
            if (Profiles.priorityOf(profile, channelId) == Priority.More) continue
            val v = Profiles.channelView(profile, channelId, now)
            val ctr = (v.clk + FeedConstants.CTR_PRIOR_CLICKS) / (v.imp + FeedConstants.CTR_PRIOR_IMPRESSIONS)
            // Cold start: a channel never shown yet has the prior CTR, which is never below the mean.
            // Volume alone decides then: it would take more than the cap of the first slots.
            val coldFlood = v.imp == 0.0 && list.size > FeedConstants.CHANNEL_CAP
            if (!coldFlood && !(ctr < mean)) continue
            qualified.add(Qualified(channelId, list))
        }
        // At most DIGEST_MAX_SHELVES shelves a page, the busiest channels first; the rest stay in the ranking.
        qualified.sortWith(compareByDescending<Qualified> { it.list.size }.thenBy { it.channelId })
        val digests = ArrayList<Section>()
        val digestIds = HashSet<String>()
        for ((channelId, list) in qualified.take(FeedConstants.DIGEST_MAX_SHELVES).map { it.channelId to it.list }) {
            val scored = Ranker.score(list, profile, options(ctx, discovery)).associateBy { it.c.videoId }
            val items = list
                .sortedWith { a, b ->
                    val pa = a.publishedMs ?: 0L
                    val pb = b.publishedMs ?: 0L
                    if (pa != pb) pb.compareTo(pa) else a.videoId.compareTo(b.videoId)
                }
                .take(FeedConstants.DIGEST_MAX_ITEMS)
                .map { ShelfItem(it.videoId, channelId, scored.getValue(it.videoId).reason, scored.getValue(it.videoId).rel) }
            list.forEach { digestIds.add(it.videoId) }
            digests.add(Section.Digest(channelId, items))
        }
        pool = pool.filter { it.videoId !in digestIds }

        var ranked = Ranker.rank(pool, profile, options(ctx, discovery))
        // A list cut short by the per-channel cap sends what the capped channels still hold to their
        // digest shelf, newest first, rather than breaking the cap or losing it.
        if (ranked.size < ctx.limit) {
            val taken = HashMap<String, Int>()
            for (r in ranked) taken[r.channelId] = (taken[r.channelId] ?: 0) + 1
            val inList = ranked.map { it.videoId }.toSet()
            val overflow = java.util.TreeMap<String, MutableList<Candidate>>()
            for (c in Ranker.filter(pool, profile, ctx.progress, ctx.groupId, ctx.now, ctx.subscribed)) {
                if (c.source != Source.Subscription && c.channelId !in ctx.subscribed) continue
                if (c.videoId in inList || (taken[c.channelId] ?: 0) < FeedConstants.CHANNEL_CAP) continue
                overflow.getOrPut(c.channelId) { ArrayList() }.add(c)
            }
            val published = candidates.associate { it.videoId to (it.publishedMs ?: 0L) }
            for ((channelId, list) in overflow) {
                val scored = Ranker.score(list, profile, options(ctx, discovery)).associateBy { it.c.videoId }
                val existing = digests.firstOrNull { it is Section.Digest && it.channelId == channelId } as Section.Digest?
                // One stray item is not a shelf; it waits for a later page.
                if (existing == null && list.size < 2) continue
                // A new shelf needs a free place under the page cap.
                if (existing == null && digests.size >= FeedConstants.DIGEST_MAX_SHELVES) continue
                val items = (existing?.items.orEmpty() + list.map { ShelfItem(it.videoId, channelId, scored.getValue(it.videoId).reason, scored.getValue(it.videoId).rel) })
                    .sortedWith { a, b ->
                        val pa = published[a.videoId] ?: 0L
                        val pb = published[b.videoId] ?: 0L
                        if (pa != pb) pb.compareTo(pa) else a.videoId.compareTo(b.videoId)
                    }
                    .take(FeedConstants.DIGEST_MAX_ITEMS)
                val section = Section.Digest(channelId, items)
                if (existing != null) digests[digests.indexOf(existing)] = section else digests.add(section)
            }
        }
        val because = ArrayList<Section>()
        val seeds = ctx.recentWatches
            .filter { it.completion >= FeedConstants.BECAUSE_SEED_MIN_COMPLETION }
            .sortedWith { a, b -> if (a.at != b.at) b.at.compareTo(a.at) else a.videoId.compareTo(b.videoId) }
        for (seed in seeds) {
            if (because.size >= FeedConstants.BECAUSE_SHELVES) break
            val items = ranked.filter { it.reason == "because:${seed.videoId}" }
            if (items.size < FeedConstants.BECAUSE_MIN_ITEMS) continue
            val taken = items.take(FeedConstants.BECAUSE_MAX_ITEMS)
            val ids = taken.map { it.videoId }.toSet()
            ranked = ranked.filter { it.videoId !in ids }
            because.add(Section.Because(seed.videoId, seed.title, taken.map(::toItem)))
        }

        var explore: Section? = null
        if (discovery >= FeedConstants.EXPLORE_MIN_DISCOVERY) {
            val items = ranked.filter { it.pool == Pool.Explore && (it.reason == "explore" || it.reason == "trending") }.take(FeedConstants.EXPLORE_MAX_ITEMS)
            if (items.size >= FeedConstants.EXPLORE_MIN_ITEMS) {
                val ids = items.map { it.videoId }.toSet()
                ranked = ranked.filter { it.videoId !in ids }
                explore = Section.Explore(items.map(::toItem))
            }
        }

        sections.add(Section.ForYou(ranked.map(::toItem)))
        sections.addAll(because)
        sections.addAll(digests)
        explore?.let { sections.add(it) }
        return sections
    }
}
