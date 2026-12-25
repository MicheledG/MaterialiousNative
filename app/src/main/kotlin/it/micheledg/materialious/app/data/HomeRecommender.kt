package it.micheledg.materialious.app.data

import it.micheledg.materialious.data.HistoryEntry
import it.micheledg.materialious.data.VideoItem
import it.micheledg.materialious.feed.Home
import it.micheledg.materialious.feed.HomeHistoryEntry
import it.micheledg.materialious.feed.HomeItem
import it.micheledg.materialious.feed.HomeRecommendation
import it.micheledg.materialious.feed.Profile
import it.micheledg.materialious.feed.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A video suggested for Home and where the suggestion came from; [seedVideoId] is the watched video it is related to. */
data class Recommendation(
    val item: VideoItem,
    val source: Source,
    val seedVideoId: String? = null,
    /** How many of the watched videos' lists hold it. */
    val seedCount: Int = 1,
)

/** What the Home feed learns from the history besides the subscriptions: videos to suggest, what was watched, the Shorts. */
data class HomeSignals(
    val recommendations: List<Recommendation> = emptyList(),
    /** The watch history, newest first: what is done, what to continue and what to seed the suggestions with. */
    val history: List<HomeHistoryEntry> = emptyList(),
    /** The history's videos as list items, for the Continue watching row (they may be in no feed). */
    val historyItems: Map<String, VideoItem> = emptyMap(),
    /** The Shorts shelf: the latest clips of the first few subscriptions, one from each in turn. */
    val shorts: List<VideoItem> = emptyList(),
) {
    /** Fraction watched of each video in the history that has a length. */
    val progress: Map<String, Double> by lazy {
        history.filter { it.lengthSeconds > 0 }.associate { it.videoId to minOf(1.0, it.progressSeconds / it.lengthSeconds) }
    }

    /** Title of every video in the history that has a length, to word a reason. */
    val titles: Map<String, String> by lazy { history.filter { it.lengthSeconds > 0 }.associate { it.videoId to it.title } }
}

/** A list item as the engine reads it; [short] is the app's Short rule, which the engine reads for feed items. */
fun VideoItem.toHomeItem(short: Boolean = hiddenByHideShorts) = HomeItem(
    videoId = videoId, title = title, authorId = authorId, type = type, lengthSeconds = lengthSeconds, published = published,
    liveNow = liveNow, isUpcoming = isUpcoming, viewCount = viewCount, short = short, publishedText = publishedText,
)

/**
 * Recommendations for Home, from the same sources the TV's Home asks (`homeData.ts`): the related videos of the last few
 * videos watched to half or more, the latest uploads of the Takeout channels, and the Shorts of the first few
 * subscriptions. The lists are fetched side by side and kept in memory for [ttlMillis] so a tab switch does not ask again;
 * which videos seed, how the lists interleave and merge is the engine's ([Home]). Every source may fail; a failure is an
 * empty list (and a line in the log), never an error, because Home does not wait for it.
 */
class HomeRecommender(
    private val history: suspend () -> List<HistoryEntry>,
    private val related: suspend (videoId: String) -> List<VideoItem>,
    /** Channels the Takeout says were watched but are not subscribed to, best first, for every round (see [Home.pickTakeoutChannels]). */
    private val takeoutChannels: suspend () -> List<String> = { emptyList() },
    /** The latest uploads of one channel. */
    private val channelLatest: suspend (channelId: String) -> List<VideoItem> = { emptyList() },
    /** The Shorts of the first few subscriptions, one list a channel. */
    private val shortLists: suspend () -> List<List<VideoItem>> = { emptyList() },
    /** The videos the search finds for a topic chip. */
    private val search: suspend (query: String) -> List<VideoItem> = { emptyList() },
    /** What the feed profile holds now: it picks the videos that seed. */
    private val profile: () -> Profile = { Profile.EMPTY },
    private val clock: () -> Long = System::currentTimeMillis,
    private val ttlMillis: Long = 30 * 60 * 1000L,
) {
    private class Entry(val at: Long, val items: List<VideoItem>)

    private val cache = HashMap<String, Entry>()
    private val lock = Mutex()
    private var signalsAt = 0L
    private var signals: HomeSignals? = null

    /** Forgets the combined answer (not the lists behind it), so the next [load] picks its sources again. */
    suspend fun invalidate() = lock.withLock { signals = null }

    /** The cached answer while it is fresh; [force] (a pull to refresh) asks again. */
    suspend fun load(force: Boolean = false): HomeSignals {
        lock.withLock {
            val known = signals
            if (!force && known != null && clock() - signalsAt < ttlMillis) return known
            if (force) cache.clear()
        }
        val entries = guarded("history") { history() }.sortedByDescending { it.watched }.distinctBy { it.videoId }
        val past = entries.map { HomeHistoryEntry(it.videoId, it.title, it.authorId, it.lengthSeconds, it.progress.toDouble(), it.watched) }
        val takeoutAll = guarded("takeoutPick") { takeoutChannels() }
        val recommendations = batch(past, takeoutAll, 0)
        val shorts = shelf()
        HomeLog.d("load: history=${entries.size} takeoutChannels=${takeoutAll.size} suggestions=${recommendations.size} shorts=${shorts.size}")
        val result = HomeSignals(recommendations, past, entries.take(HISTORY_ITEMS).associate { it.videoId to it.toItem() }, shorts)
        lock.withLock { signals = result; signalsAt = clock(); lastHistory = past; lastTakeout = takeoutAll; page = 0; exhausted = false }
        return result
    }

    /** The Shorts shelf: one clip from each channel's list in turn. */
    private suspend fun shelf(): List<VideoItem> {
        val lists = guarded("shorts") { shortLists() }
        val byId = HashMap<String, VideoItem>()
        lists.forEach { l -> l.forEach { byId.putIfAbsent(it.videoId, it) } }
        return Home.interleaveShorts(lists.map { l -> l.map { it.toHomeItem(short = true) } }).mapNotNull { byId[it.videoId] }
    }

    /**
     * One round of suggestions: the related lists of [Home.RELATED_SEEDS] watched videos and the latest uploads of
     * [Home.TAKEOUT_CHANNELS] Takeout channels, [round] steps down the lists, as the engine merges them.
     */
    private suspend fun batch(past: List<HomeHistoryEntry>, takeoutAll: List<String>, round: Int): List<Recommendation> {
        val seeds = Home.relatedSeeds(past, profile(), clock(), Home.RELATED_SEEDS, round * Home.RELATED_SEEDS)
        val byId = HashMap<String, VideoItem>()
        val lists = coroutineScope {
            seeds.map { seed -> async { seed.videoId to fromCache("seed:${seed.videoId}", "related") { related(seed.videoId) }.take(Home.RELATED_PER_SEED) } }.awaitAll()
        }
        val takeout = takeoutAll.drop(round * Home.TAKEOUT_CHANNELS).take(Home.TAKEOUT_CHANNELS)
        val takeoutLists = coroutineScope {
            takeout.map { id -> async { fromCache("channel:$id", "takeoutChannel") { channelLatest(id) }.take(Home.TAKEOUT_PER_CHANNEL) } }.awaitAll()
        }
        (lists.flatMap { it.second } + takeoutLists.flatten()).forEach { byId.putIfAbsent(it.videoId, it) }
        val related = Home.interleaveRelated(lists.map { (seed, items) -> seed to items.map { it.toHomeItem() } })
        val merged = Home.withTakeoutChannels(related, takeoutLists.map { l -> l.map { it.toHomeItem() } })
        HomeLog.d("round $round: related seeds=${seeds.size} items=${lists.sumOf { it.second.size }} empty=${lists.count { it.second.isEmpty() }}; takeout channels=${takeout.size} items=${takeoutLists.sumOf { it.size }} empty=${takeoutLists.count { it.isEmpty() }}; merged=${merged.size}")
        return merged.mapNotNull { r: HomeRecommendation -> byId[r.item.videoId]?.let { Recommendation(it, r.source, r.seedVideoId, r.seedCount) } }
    }

    private val moreLock = Mutex()
    private var page = 0
    private var exhausted = false
    private var lastHistory: List<HomeHistoryEntry> = emptyList()
    private var lastTakeout: List<String> = emptyList()

    /**
     * The next round of suggestions (older seeds, more Takeout channels), added to what [load] answered; false when
     * there was nothing new or one is already on its way. Home asks for it near the end of its list, because the
     * engine's list can end early.
     */
    suspend fun more(): Boolean {
        val known = lock.withLock { if (exhausted) null else signals } ?: return false
        if (!moreLock.tryLock()) return false
        try {
            val round = lock.withLock { page + 1 }
            val have = known.recommendations.mapTo(HashSet()) { it.item.videoId }
            val fresh = batch(lastHistory, lastTakeout, round).filter { it.item.videoId !in have }
            return lock.withLock {
                if (signals !== known) return@withLock false
                page = round
                if (fresh.isEmpty()) { exhausted = true; return@withLock false }
                signals = known.copy(recommendations = known.recommendations + fresh)
                true
            }
        } finally {
            moreLock.unlock()
        }
    }

    private fun HistoryEntry.toItem() = VideoItem(
        videoId = videoId, title = title, author = author, authorId = authorId.orEmpty(),
        videoThumbnails = if (thumbnail.isBlank()) emptyList() else listOf(it.micheledg.materialious.data.Thumbnail(url = thumbnail)), lengthSeconds = lengthSeconds,
    )

    /** What the search finds for a topic chip, kept for [ttlMillis] like the other lists. */
    suspend fun topic(token: String, watchedTitles: Collection<String> = emptyList()): List<VideoItem> {
        val query = it.micheledg.materialious.feed.Chips.query(token, watchedTitles)
        return fromCache("topic:$query", "topicChip") { search(query) }
    }

    private suspend fun fromCache(key: String, what: String, fetch: suspend () -> List<VideoItem>): List<VideoItem> {
        lock.withLock { cache[key]?.takeIf { clock() - it.at < ttlMillis }?.let { return it.items } }
        val items = guarded(what) { fetch() }
        // A failed or empty answer is not kept: the next load tries again.
        if (items.isNotEmpty()) lock.withLock { cache[key] = Entry(clock(), items) }
        return items
    }

    private suspend fun <T> guarded(what: String, block: suspend () -> List<T>): List<T> =
        try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) {
            // A source that fails is silent on screen; the log is where it shows (the class and code, never a body).
            HomeLog.d("source failed: $what ${e.javaClass.simpleName}${(e as? it.micheledg.materialious.network.BackendException)?.let { " code=${it.code}" }.orEmpty()}")
            emptyList()
        }

    companion object {
        const val HISTORY_ITEMS = 50
    }
}

/** When the app was last left, so Home asks again on coming back after [AFTER_MS] or more. */
class HomeAway {
    private var leftAt: Long? = null

    fun left(now: Long) { leftAt = now }

    /** True once, when the time since the app was left reaches [AFTER_MS]; a start with no stop before it (the first) is not stale. */
    fun stale(now: Long): Boolean {
        val at = leftAt ?: return false
        leftAt = null
        return now - at >= AFTER_MS
    }

    companion object { const val AFTER_MS = 10 * 60 * 1000L }
}
