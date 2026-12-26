package it.micheledg.materialious.feed

/**
 * How Home is put together from its sources: the Kotlin port of `src/lib/feed/engine/home.ts` of the web fork, which
 * the TV's rows and the web's new UI use too. The golden vectors `home-*.json` hold the two to the same answer; change
 * one and the other in the same step.
 */

/** A video of a subscription feed, a related list, a search or a channel, as the lists give it. */
data class HomeItem(
    val videoId: String,
    val title: String = "",
    val authorId: String = "",
    val type: String = "video",
    val lengthSeconds: Int = 0,
    /** Seconds since epoch, 0 when the list does not say. */
    val published: Long = 0,
    val liveNow: Boolean = false,
    val isUpcoming: Boolean = false,
    /** Views, or the viewers of a live; null when the list does not say. */
    val viewCount: Long? = null,
    /** The platform's Short rule applied to a feed item; read for the subscription and Takeout channel sources only. */
    val short: Boolean = false,
    /** The age in words ("2 days ago"), read when [published] is missing. */
    val publishedText: String = "",
)

data class HomeRecommendation(
    val item: HomeItem,
    val source: Source,
    val seedVideoId: String? = null,
    /** How many of the watched videos' lists hold it. */
    val seedCount: Int = 1,
)

data class HomeHistoryEntry(
    val videoId: String,
    val title: String,
    val authorId: String?,
    val lengthSeconds: Int,
    val progressSeconds: Double,
    val watchedMs: Long,
)

data class HomeResult(val sections: List<Section>, val titles: Map<String, String>)

/** A block of a vertical Home. */
sealed interface HomeBlock {
    data class Grid(val items: List<ShelfItem>) : HomeBlock
    data class Shelf(val section: Section, val items: List<ShelfItem>) : HomeBlock
    data object Shorts : HomeBlock
}

/** A row of the TV's Home. */
sealed interface TvRow {
    data class ForYou(val items: List<ShelfItem>) : TvRow
    data object Shorts : TvRow
    data class Continue(val items: List<ShelfItem>) : TvRow
    data class Because(val seedVideoId: String, val seedTitle: String, val items: List<ShelfItem>) : TvRow
    data class Digest(val channelId: String, val items: List<ShelfItem>) : TvRow
    data class Explore(val items: List<ShelfItem>) : TvRow
    data class Topic(val items: List<ShelfItem>) : TvRow
}

object Home {
    const val RELATED_SHORT_MAX_SECONDS = 60
    const val HEAD = 8
    const val SHORTS_AFTER = 24
    const val SHORTS_SHELF_MAX = 15
    const val SHORTS_CHANNELS = 5
    const val TV_ROW_LIMIT = 40
    const val RELATED_SEEDS = 5
    const val RELATED_PER_SEED = 15
    const val TAKEOUT_CHANNELS = 6
    const val TAKEOUT_PER_CHANNEL = 3
    const val SEED_MIN_PROGRESS = 0.5

    /** A video as an engine candidate; null without an id and a channel. */
    fun toCandidate(item: HomeItem, source: Source, seedVideoId: String? = null, now: Long? = null, seedCount: Int = 1): Candidate? {
        if (item.videoId.isEmpty() || item.authorId.isEmpty()) return null
        val feedItem = source == Source.Subscription || source == Source.TakeoutChannel
        val published = item.published.takeIf { it > 0 }?.times(1000)
        val age = if (published != null || now == null) null else Age.ofText(item.publishedText)
        return Candidate(
            videoId = item.videoId, title = item.title, channelId = item.authorId,
            publishedMs = published ?: age?.let { now!! - it },
            lengthSeconds = item.lengthSeconds,
            isLive = item.liveNow || item.isUpcoming || item.type == "stream",
            viewCount = item.viewCount?.takeIf { it >= 0 },
            // A related item does not say it is a Short; a video of a minute or less is taken for one.
            isShort = if (feedItem) item.short else item.type == "shortVideo" || item.lengthSeconds in 1..RELATED_SHORT_MAX_SECONDS,
            source = source, seedVideoId = seedVideoId?.takeIf { it.isNotEmpty() }, seedCount = maxOf(1, seedCount),
        )
    }

    /**
     * The watched videos asked for related lists, the most telling first: watched to half or more, recent, and from a
     * channel the viewer comes back to. One per channel, so an evening of highlights is one seed; no Shorts. Ties go
     * to the later watch, then the id. The other videos of a channel follow once every channel had its turn.
     */
    fun relatedSeeds(history: List<HomeHistoryEntry>, profile: Profile, now: Long, count: Int = RELATED_SEEDS, skip: Int = 0): List<HomeHistoryEntry> {
        val scored = history
            .filter { it.lengthSeconds > RELATED_SHORT_MAX_SECONDS && it.progressSeconds / it.lengthSeconds >= SEED_MIN_PROGRESS }
            .map { h ->
                h to Maths.round6(
                    minOf(1.0, h.progressSeconds / h.lengthSeconds) * Maths.decay(now - h.watchedMs, FeedConstants.SEED_HALF_LIFE_DAYS) *
                        (0.3 + 0.7 * Profiles.affinityNorm(Profiles.channelView(profile, h.authorId.orEmpty(), now))),
                )
            }
            .sortedWith(compareByDescending<Pair<HomeHistoryEntry, Double>> { it.second }.thenByDescending { it.first.watchedMs }.thenBy { it.first.videoId })
        val turns = ArrayList<ArrayList<HomeHistoryEntry>>()
        val taken = HashMap<String, Int>()
        for ((h, _) in scored) {
            val channel = h.authorId?.takeIf { it.isNotEmpty() } ?: h.videoId
            val turn = taken[channel] ?: 0
            taken[channel] = turn + 1
            if (turn == turns.size) turns.add(ArrayList())
            turns[turn].add(h)
        }
        return turns.flatten().drop(skip).take(count)
    }

    /** One item from each seed's list in turn, so no single seed owns the front; repeats and unusable items dropped. */
    fun interleaveRelated(lists: List<Pair<String, List<HomeItem>>>, perSeed: Int = RELATED_PER_SEED): List<HomeRecommendation> {
        val out = ArrayList<HomeRecommendation>()
        val seen = HashSet<String>()
        val counts = HashMap<String, Int>()
        for ((_, items) in lists) for (id in items.take(perSeed).mapTo(HashSet()) { it.videoId }) if (id.isNotEmpty()) counts[id] = (counts[id] ?: 0) + 1
        for (i in 0 until perSeed) for ((seed, items) in lists) {
            val item = items.getOrNull(i) ?: continue
            if (toCandidate(item, Source.RelatedRecent, seed) == null || !seen.add(item.videoId)) continue
            out += HomeRecommendation(item, Source.RelatedRecent, seed, counts[item.videoId] ?: 1)
        }
        return out
    }

    /** The Takeout channels not subscribed to, best affinity first (ties by id). */
    fun pickTakeoutChannels(profile: Profile, subscribed: Set<String>, now: Long, count: Int = TAKEOUT_CHANNELS): List<String> =
        profile.channels.filter { (id, devices) -> FeedConstants.TAKEOUT_DEVICE in devices && id !in subscribed }.keys
            .map { it to Profiles.affinityNorm(Profiles.channelView(profile, it, now)) }
            .sortedWith(compareByDescending<Pair<String, Double>> { it.second }.thenBy { it.first })
            .take(count).map { it.first }

    /** The related candidates, then the first uploads of each Takeout channel, then the trending list, repeats dropped. */
    fun withTakeoutChannels(related: List<HomeRecommendation>, takeoutLists: List<List<HomeItem>>, trending: List<HomeItem> = emptyList()): List<HomeRecommendation> {
        val out = ArrayList(related)
        val seen = related.mapTo(HashSet()) { it.item.videoId }
        for (list in takeoutLists) for (item in list.take(TAKEOUT_PER_CHANNEL)) {
            if (toCandidate(item, Source.TakeoutChannel) == null || !seen.add(item.videoId)) continue
            out += HomeRecommendation(item, Source.TakeoutChannel)
        }
        for (item in trending) {
            if (toCandidate(item, Source.Trending) == null || !seen.add(item.videoId)) continue
            out += HomeRecommendation(item, Source.Trending)
        }
        return out
    }

    /** The sections of Home: every source as candidates, the history as what is done and what to continue. */
    fun assemble(
        feed: List<HomeItem>, recommendations: List<HomeRecommendation>, history: List<HomeHistoryEntry>, profile: Profile, now: Long,
        extra: List<HomeRecommendation> = emptyList(), groupId: String? = null, topic: String? = null,
        subscribed: Set<String> = emptySet(),
        /** videoId to times its card was shown on this device without being opened. */
        seen: Map<String, Int> = emptyMap(),
    ): HomeResult {
        val candidates = ArrayList<Candidate>()
        for (item in feed) toCandidate(item, Source.Subscription, now = now)?.let(candidates::add)
        val more = if (topic != null) extra else emptyList()
        for (r in recommendations + more) toCandidate(r.item, r.source, r.seedVideoId, now, r.seedCount)?.let(candidates::add)
        val progress = LinkedHashMap<String, Double>()
        val partial = ArrayList<PartialWatch>()
        val recent = ArrayList<RecentWatch>()
        val titles = LinkedHashMap<String, String>()
        for (h in history) {
            if (h.lengthSeconds <= 0) continue
            val ratio = minOf(1.0, h.progressSeconds / h.lengthSeconds)
            progress[h.videoId] = ratio
            titles[h.videoId] = h.title
            if (h.authorId.isNullOrEmpty()) continue
            partial += PartialWatch(
                h.videoId, h.title, h.authorId, ratio,
                watchedSeconds = minOf(h.progressSeconds, h.lengthSeconds.toDouble()), remainingSeconds = maxOf(0.0, h.lengthSeconds - h.progressSeconds), at = h.watchedMs,
            )
            recent += RecentWatch(h.videoId, h.title, h.authorId, h.watchedMs, ratio)
        }
        val sections = Shelves.build(candidates, profile, FeedContext(now = now, groupId = groupId, topic = topic, progress = progress, partial = partial, recentWatches = recent, subscribed = subscribed, seen = seen, titles = titles))
        return HomeResult(sections, titles)
    }

    /** The Shorts shelf: one clip from each channel's list in turn, repeats dropped. */
    fun interleaveShorts(lists: List<List<HomeItem>>, max: Int = SHORTS_SHELF_MAX): List<HomeItem> {
        val seen = HashSet<String>()
        val out = ArrayList<HomeItem>()
        var index = 0
        while (out.size < max && lists.any { index < it.size }) {
            for (list in lists) {
                val item = list.getOrNull(index) ?: continue
                if (item.videoId.isEmpty() || !seen.add(item.videoId)) continue
                out += item
            }
            index++
        }
        return out
    }

    /**
     * The page order of a vertical Home: Continue, the first [head] items of For you, the Because / digest / Explore shelves, the
     * next items up to [shortsAfter], the Shorts shelf when [shorts], the rest.
     */
    fun layout(sections: List<Section>, head: Int = HEAD, shortsAfter: Int = SHORTS_AFTER, shorts: Boolean = false): List<HomeBlock> {
        val blocks = ArrayList<HomeBlock>()
        val items = sections.filter { it is Section.ForYou || it is Section.Group }.flatMap { it.items }
        for (s in sections) if (s is Section.Continue && s.items.isNotEmpty()) blocks += HomeBlock.Shelf(s, s.items)
        if (items.isNotEmpty()) blocks += HomeBlock.Grid(items.take(head))
        for (s in sections) if ((s is Section.Because || s is Section.Digest || s is Section.Explore) && s.items.isNotEmpty()) blocks += HomeBlock.Shelf(s, s.items)
        if (shorts) {
            val after = maxOf(head, shortsAfter)
            if (items.size > head) blocks += HomeBlock.Grid(items.subList(head, minOf(after, items.size)))
            blocks += HomeBlock.Shorts
            if (items.size > after) blocks += HomeBlock.Grid(items.drop(after))
        } else if (items.size > head) blocks += HomeBlock.Grid(items.drop(head))
        return blocks
    }

    /** The rows of a horizontal Home: For you, Shorts, Continue, the shelves in the engine's order. */
    fun tvRows(sections: List<Section>, shorts: Boolean = false): List<TvRow> {
        val shelves = ArrayList<TvRow>()
        var forYou: TvRow? = null
        var continuing: TvRow? = null
        var topic = false
        for (s in sections) {
            if (s.items.isEmpty()) continue
            when (s) {
                is Section.ForYou -> forYou = TvRow.ForYou(s.items)
                is Section.Continue -> continuing = TvRow.Continue(s.items)
                is Section.Group -> { topic = true; shelves += TvRow.Topic(s.items) }
                is Section.Because -> shelves += TvRow.Because(s.seedVideoId, s.seedTitle, s.items)
                is Section.Digest -> shelves += TvRow.Digest(s.channelId, s.items)
                is Section.Explore -> shelves += TvRow.Explore(s.items)
            }
        }
        if (topic) return shelves
        return listOfNotNull(forYou) + (if (shorts) listOf(TvRow.Shorts) else emptyList()) + listOfNotNull(continuing) + shelves
    }
}
