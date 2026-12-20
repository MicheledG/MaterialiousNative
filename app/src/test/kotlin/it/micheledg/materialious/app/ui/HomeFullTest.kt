package it.micheledg.materialious.app.ui

import it.micheledg.materialious.app.data.HomeLog
import it.micheledg.materialious.app.data.HomeRecommender
import it.micheledg.materialious.app.data.HomeSignals
import it.micheledg.materialious.data.HistoryEntry
import it.micheledg.materialious.data.VideoItem
import it.micheledg.materialious.feed.ChannelEntry
import it.micheledg.materialious.feed.Prefs
import it.micheledg.materialious.feed.Profile
import it.micheledg.materialious.feed.Reg
import it.micheledg.materialious.feed.Section
import it.micheledg.materialious.feed.Source
import it.micheledg.materialious.network.FeedVideo
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Home against a realistic account: 150 subscriptions, a long history and one channel that uploads all day. The feed
 * is served in pages of 30, newest first, as the server does. Counts only; nothing here is real data.
 */
class HomeFullTest {
    private val now = 1_800_000_000L
    private val log = ArrayList<String>()
    private var oldSink: (String) -> Unit = {}

    @Before fun capture() { oldSink = HomeLog.sink; HomeLog.sink = { log += it } }
    @After fun restore() { HomeLog.sink = oldSink }

    private val subscribed = (1..150).map { "UCsub$it" }

    /** The 40 newest uploads are the prolific channel's; after them the others come one by one, a few Shorts among them. */
    private val feed: List<FeedVideo> = run {
        val dazn = (1..40).map { FeedVideo(videoId = "dz$it", title = "Highlights $it", author = "Prolific", authorId = "UCprolific", lengthSeconds = 600, published = now - it * 600L) }
        val others = (1..200).map {
            val short = it % 9 == 0
            FeedVideo(
                type = if (short) "shortVideo" else "video", videoId = "o$it", title = "Upload $it about topic${it % 7}", author = "Sub ${it % 120}", authorId = subscribed[it % 120],
                lengthSeconds = if (short) 30 else 480 + it, published = now - 24_000L - it * 900L,
            )
        }
        dazn + others
    }
    private fun page(n: Int) = feed.drop((n - 1) * 30).take(30)

    private val history = (1..60).map { HistoryEntry("h$it", "Watched $it", "Chan", subscribed[it % 60], "", 600, if (it % 5 == 0) 200 else 590, (100L - it) * 60_000) }

    private fun related(seed: String) = (1..10).map {
        val n = seed.removePrefix("h").toInt() * 100 + it
        VideoItem(videoId = "r$n", title = "Related $n", author = "Other ${n % 40}", authorId = "UCother${n % 40}", lengthSeconds = 700, published = now - 3 * 86_400L - n * 60L)
    }

    private val profile = Profile(
        channels = subscribed.take(60).associateWith { mapOf("tk" to ChannelEntry(n = 6.0, c = 4.0, l = 1.0, lastWatchedDay = 20_000, updatedAtMin = now / 60 - 600, impressions = 10, clicks = 3)) },
    )

    private suspend fun signals(
        popularLive: Boolean = false, topics: List<String> = emptyList(), relatedWorks: Boolean = true,
    ): HomeSignals {
        val live = VideoItem(videoId = "liveX", title = "Random challenge", author = "Nobody", authorId = "UCnobody", liveNow = true, published = now)
        val rec = HomeRecommender(
            history = { history },
            related = { id -> (if (popularLive) listOf(live) else emptyList()) + if (relatedWorks) related(id) else emptyList() },
            topicQueries = { topics },
            search = { q -> (1..10).map { VideoItem(videoId = "s-${q.hashCode()}-$it", title = "$q $it", author = "S", authorId = "UCs$it", lengthSeconds = 500, published = now - 86_400L) } },
            clock = { 0L },
        )
        return rec.load()
    }

    private fun forYou(h: HomeFeed) = h.sections.filter { it is Section.ForYou }.flatMap { it.items }

    /** What Home does by itself: ask for pages until For you is full or the pages run out. */
    private fun filled(home: HomeSignals, profile: Profile = this.profile, target: Int = 40, maxPages: Int = 9): Pair<HomeFeed, Int> {
        var pages = 1
        var h = homeFeed(page(1), home, profile, HomeChip.Filter(FeedFilter.All), now)
        while (forYou(h).size < target && pages < maxPages) {
            pages++
            h = homeFeed((1..pages).flatMap { page(it) }, home, profile, HomeChip.Filter(FeedFilter.All), now)
        }
        return h to pages
    }

    /** The owner's Home as the phone drew it: one page of the prolific channel, a random live stream the only suggestion. */
    @Test fun `before - one page of the prolific channel and a lone live stream leave Home with a card and a shelf`() = runTest {
        val live = VideoItem(videoId = "liveX", title = "Random challenge", author = "Nobody", authorId = "UCnobody", liveNow = true, published = now)
        val passThrough = Profile(channels = profile.channels, prefs = Prefs(follow = mapOf("random challenge" to Reg(true, 1))))
        val h = homeFeed(page(1), HomeSignals(listOf(it.micheledg.materialious.app.data.Recommendation(live, Source.Popular))), passThrough, HomeChip.Filter(FeedFilter.All), now)
        println("HOME-FULL before: forYou=${forYou(h).size} first=${forYou(h).firstOrNull()?.videoId} digests=${h.sections.count { it is Section.Digest }}")
        assertEquals(listOf("liveX"), forYou(h).map { it.videoId })
    }

    @Test fun `Home fills itself by asking for more pages, and reaches at least forty items, when the related lists are empty`() = runTest {
        val home = signals(relatedWorks = false)
        val (h, pages) = filled(home)
        val items = forYou(h)
        println("HOME-FULL after (related empty): forYou=${items.size} pages=$pages sections=${h.sections.map { it::class.simpleName to it.items.size }} shorts=${h.shorts.size}")
        assertTrue("items=${items.size}", items.size >= 40)
        assertTrue(h.sections.any { it is Section.Digest })
    }

    @Test fun `Home reaches forty items from the subscriptions alone, with no suggestion at all`() = runTest {
        val rec = HomeRecommender(history = { emptyList() }, related = { emptyList() }, clock = { 0L })
        val (h, pages) = filled(rec.load())
        println("HOME-FULL after (no suggestion): forYou=${forYou(h).size} pages=$pages")
        assertTrue(forYou(h).size >= 40)
    }

    @Test fun `the first slot is a personal pick and the mix holds subscriptions and what relates to the history`() = runTest {
        val home = signals()
        val (h, _) = filled(home)
        val items = forYou(h)
        val reasons = items.map { it.reason.substringBefore(':') }
        println("HOME-FULL reasons=${reasons.groupingBy { it }.eachCount()} first=${reasons.first()}")
        assertTrue(items.first().videoId.startsWith("o") || items.first().videoId.startsWith("r"))
        assertTrue(reasons.contains("subscribed") || reasons.contains("because"))
        assertTrue(items.any { it.videoId.startsWith("r") })
        assertTrue(items.none { it.videoId in home.seen })
    }

    @Test fun `a live stream of an unknown channel never leads Home, unless it speaks of a followed topic`() = runTest {
        val home = signals(popularLive = true)
        val (h, _) = filled(home)
        assertFalse(forYou(h).any { it.videoId == "liveX" })
        val follows = Profile(channels = profile.channels, prefs = Prefs(follow = mapOf("random challenge" to Reg(true, 1))))
        val (f, _) = filled(home, follows)
        println("HOME-FULL follow: ${f.sections.map { s -> s::class.simpleName to s.items.any { it.videoId == "liveX" } }} ${log.last { it.startsWith("build:") }}")
        assertTrue(f.sections.any { s -> s.items.any { it.videoId == "liveX" } })
    }

    @Test fun `discovery comes from the profile's topics when the history has no related videos`() = runTest {
        val rec = HomeRecommender(
            history = { emptyList() }, related = { emptyList() }, topicQueries = { listOf("formula one") },
            search = { q -> (1..10).map { VideoItem(videoId = "s$it", title = "$q $it", authorId = "UCs$it", lengthSeconds = 500, published = now - 86_400L) } }, clock = { 0L },
        )
        val home = rec.load()
        assertEquals(10, home.recommendations.size)
        assertTrue(home.recommendations.all { it.source == Source.RelatedRecent && it.seedVideoId == null })
    }

    @Test fun `Shorts of the subscriptions make a shelf of their own, outside For you`() = runTest {
        val h = homeFeed((1..9).flatMap { page(it) }, signals(), profile, HomeChip.Filter(FeedFilter.All), now)
        assertTrue(h.shorts.size >= 4)
        assertTrue(forYou(h).none { it.videoId in h.shorts })
    }

    @Test fun `the log says per source what came in, what stayed and why the rest went`() = runTest {
        val (_, _) = filled(signals())
        val line = log.last { it.startsWith("build:") }
        println("HOME-FULL log: $line")
        assertTrue(line.contains("subscription: in="))
        assertTrue(line.contains("relatedRecent: in="))
    }
}
