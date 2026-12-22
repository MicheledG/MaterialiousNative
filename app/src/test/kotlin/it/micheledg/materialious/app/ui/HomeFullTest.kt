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

    private val history = (1..60).map { HistoryEntry("h$it", "Telescope mirrors $it", "Chan", subscribed[it % 60], "", 600, if (it % 5 == 0) 200 else 590, (100L - it) * 60_000) }

    private fun related(seed: String) = (1..10).map {
        val n = seed.removePrefix("h").toInt() * 100 + it
        VideoItem(videoId = "r$n", title = "Telescope mirrors explained $n", author = "Other ${n % 40}", authorId = "UCother${n % 40}", lengthSeconds = 700, viewCount = 50_000, published = now - 3 * 86_400L - n * 60L)
    }

    private val profile = Profile(
        channels = subscribed.take(60).associateWith { mapOf("tk" to ChannelEntry(n = 6.0, c = 4.0, l = 1.0, lastWatchedDay = 20_000, updatedAtMin = now / 60 - 600, impressions = 10, clicks = 3)) },
    )

    private val clips = (1..4).map { c -> (1..5).map { VideoItem(type = "shortVideo", videoId = "sh$c-$it", title = "Clip $c $it", author = "Clipper $c", authorId = "UCclip$c") } }

    private suspend fun signals(lives: Int = 0, relatedWorks: Boolean = true): HomeSignals {
        val liveStreams = (1..lives).map { VideoItem(videoId = "live$it", title = "Live stream $it", author = "Nobody $it", authorId = "UCnobody$it", liveNow = true, published = now) }
        val rec = HomeRecommender(
            history = { history },
            related = { id -> liveStreams + if (relatedWorks) related(id) else emptyList() },
            shortLists = { clips },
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
    }

    @Test fun `live streams of strangers in the related lists never reach For you`() = runTest {
        val (h, _) = filled(signals(lives = 3))
        val live = forYou(h).filter { it.videoId.startsWith("live") }
        println("HOME-FULL lives in For you: ${live.size} of ${forYou(h).size}")
        assertTrue(live.isEmpty())
    }

    @Test fun `the Shorts shelf is the first subscriptions' clips, one from each in turn, outside For you`() = runTest {
        val home = signals()
        val h = homeFeed((1..9).flatMap { page(it) }, home, profile, HomeChip.Filter(FeedFilter.All), now)
        assertEquals(listOf("sh1-1", "sh2-1", "sh3-1", "sh4-1", "sh1-2", "sh2-2"), h.shorts.take(6))
        // The shelf stops after the round that reaches fifteen, as the TV's does: four channels give sixteen.
        assertEquals(16, h.shorts.size)
        assertTrue(forYou(h).none { it.videoId in h.shorts })
        // Another chip has no shelf.
        assertTrue(homeFeed(page(1), home, profile, HomeChip.Filter(FeedFilter.Videos), now).shorts.isEmpty())
    }

    @Test fun `the log says per source what came in, what stayed and why the rest went`() = runTest {
        val (_, _) = filled(signals())
        val line = log.last { it.startsWith("build:") }
        println("HOME-FULL log: $line")
        assertTrue(line.contains("subscription: in="))
        assertTrue(line.contains("relatedRecent: in="))
    }
}
