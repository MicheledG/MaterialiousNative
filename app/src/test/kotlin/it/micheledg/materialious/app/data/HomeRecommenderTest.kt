package it.micheledg.materialious.app.data

import it.micheledg.materialious.data.HistoryEntry
import it.micheledg.materialious.data.VideoItem
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeRecommenderTest {
    private fun entry(id: String, watchedAt: Long, progress: Int = 600, length: Int = 600) =
        HistoryEntry(id, id, "A", "UC", "", length, progress, watchedAt)

    private fun item(id: String) = VideoItem(videoId = id, title = id, authorId = "UC$id")

    private class Calls { val related = mutableListOf<String>(); var searches = mutableListOf<String>(); var clock = 0L }

    private fun recommender(
        calls: Calls,
        history: List<HistoryEntry>,
        related: (String) -> List<VideoItem> = { listOf(item("$it-1"), item("$it-2"), item("$it-3")) },
        search: (String) -> List<VideoItem> = { listOf(item("s-$it-1"), item("s-$it-2")) },
    ) = HomeRecommender(
        history = { history },
        related = { calls.related += it; related(it) },
        search = { calls.searches += it; search(it) },
        clock = { calls.clock },
    )

    @Test fun `the last five videos watched to half or more seed it, newest first, one from each in turn`() = runTest {
        val calls = Calls()
        val history = (1..12).map { entry("v$it", watchedAt = it.toLong()) }
        val out = recommender(calls, history).load()
        assertEquals(setOf("v12", "v11", "v10", "v9", "v8"), calls.related.toSet())
        assertEquals(listOf("v12-1", "v11-1", "v10-1", "v9-1", "v8-1", "v12-2", "v11-2", "v10-2", "v9-2"), out.recommendations.map { it.item.videoId }.take(9))
        assertTrue(out.recommendations.all { r -> r.source == it.micheledg.materialious.feed.Source.RelatedRecent && r.seedVideoId != null })
    }

    @Test fun `a video barely watched seeds nothing, and no search stands in for an empty related list`() = runTest {
        val calls = Calls()
        val out = recommender(calls, listOf(entry("a", 2, progress = 100), entry("b", 1)), related = { emptyList() }).load()
        assertEquals(listOf("b"), calls.related)
        assertTrue(out.recommendations.isEmpty())
        assertTrue(calls.searches.isEmpty())
    }

    @Test fun `the history is what is done and what is started, with its titles`() = runTest {
        val history = listOf(entry("done", 3, progress = 540), entry("half", 2, progress = 300), entry("fresh", 1, progress = 0), entry("nolength", 0, length = 0))
        val out = recommender(Calls(), history).load()
        assertEquals(listOf("done", "half", "fresh", "nolength"), out.history.map { it.videoId })
        assertEquals(mapOf("done" to 0.9, "half" to 0.5, "fresh" to 0.0), out.progress)
        assertEquals(setOf("done", "half", "fresh"), out.titles.keys)
    }

    @Test fun `the Shorts shelf takes one clip from each channel's list in turn`() = runTest {
        val rec = HomeRecommender(
            history = { emptyList() }, related = { emptyList() },
            shortLists = { listOf(listOf(item("a1"), item("a2")), listOf(item("b1"), item("a1")), emptyList(), listOf(item("d1"))) },
            clock = { 0L },
        )
        assertEquals(listOf("a1", "b1", "d1", "a2"), rec.load().shorts.map { it.videoId })
    }

    @Test fun `a failing Shorts source leaves the shelf empty`() = runTest {
        val rec = HomeRecommender(history = { emptyList() }, related = { emptyList() }, shortLists = { error("offline") }, clock = { 0L })
        assertTrue(rec.load().shorts.isEmpty())
    }

    @Test fun `a seed that fails does not take the others down`() = runTest {
        val history = listOf(entry("bad", 2), entry("good", 1))
        val out = recommender(Calls(), history, related = { if (it == "bad") throw java.io.IOException("x") else listOf(item("g")) }).load()
        assertEquals(listOf("g"), out.recommendations.map { it.item.videoId })
    }

    @Test fun `every source failing leaves Home with just its subscriptions`() = runTest {
        val out = recommender(Calls(), listOf(entry("a", 1)), related = { throw java.io.IOException() }).load()
        assertTrue(out.recommendations.isEmpty())
    }

    @Test fun `the answer is kept for the time to live and a refresh asks again`() = runTest {
        val calls = Calls()
        val r = recommender(calls, listOf(entry("a", 1)))
        r.load()
        calls.clock = 10 * 60_000
        r.load()
        assertEquals(1, calls.related.size)
        calls.clock = 31 * 60_000
        r.load()
        assertEquals(2, calls.related.size)
        r.load(force = true)
        assertEquals(3, calls.related.size)
    }

    @Test fun `a repeated video is listed once`() = runTest {
        val history = listOf(entry("a", 2), entry("b", 1))
        val out = recommender(Calls(), history, related = { listOf(item("same"), item("only-$it")) }).load()
        assertEquals(listOf("same", "only-a", "only-b"), out.recommendations.map { it.item.videoId })
    }

    @Test fun `the latest of each takeout channel joins the recommendations, one from each source in turn`() = runTest {
        val rec = HomeRecommender(
            history = { listOf(entry("v1", 1)) },
            related = { listOf(item("rel-1")) },
            takeoutChannels = { listOf("UCa", "UCb") },
            channelLatest = { id -> (1..7).map { VideoItem(videoId = "$id-$it", authorId = id) } },
            clock = { 0L },
        )
        val out = rec.load().recommendations
        // The related list leads and each Takeout channel follows with its first three uploads, as on the TV.
        assertEquals(listOf("rel-1", "UCa-1", "UCa-2"), out.take(3).map { it.item.videoId })
        assertEquals(1 + 3 + 3, out.size)
        assertEquals(it.micheledg.materialious.feed.Source.RelatedRecent, out.first().source)
        assertEquals(it.micheledg.materialious.feed.Source.TakeoutChannel, out[1].source)
    }

    @Test fun `a failing takeout source leaves the rest alone`() = runTest {
        val rec = HomeRecommender(
            history = { listOf(entry("v1", 1)) }, related = { listOf(item("rel-1")) },
            takeoutChannels = { error("offline") }, clock = { 0L },
        )
        assertEquals(listOf("rel-1"), rec.load().recommendations.map { it.item.videoId })
    }

    @Test fun `invalidate picks the takeout channels again, the lists behind them stay cached`() = runTest {
        var channels = emptyList<String>()
        var fetches = 0
        val rec = HomeRecommender(
            history = { listOf(entry("v1", 1)) }, related = { listOf(item("rel-1")) },
            takeoutChannels = { channels },
            channelLatest = { id -> fetches++; listOf(VideoItem(videoId = "$id-1", authorId = id)) },
            clock = { 0L },
        )
        assertEquals(listOf("rel-1"), rec.load().recommendations.map { it.item.videoId })
        channels = listOf("UCa")
        assertEquals(listOf("rel-1"), rec.load().recommendations.map { it.item.videoId })
        rec.invalidate()
        assertEquals(listOf("rel-1", "UCa-1"), rec.load().recommendations.map { it.item.videoId })
        rec.invalidate(); rec.load()
        assertEquals(1, fetches)
    }

    @Test fun `more adds the next older seeds, once, and says when there is nothing left`() = runTest {
        val calls = Calls()
        val history = (1..11).map { entry("v$it", watchedAt = it.toLong()) }
        val rec = recommender(calls, history)
        assertEquals(false, rec.more())
        val first = rec.load().recommendations.map { it.item.videoId }.toSet()
        assertEquals(setOf("v11", "v10", "v9", "v8", "v7"), calls.related.toSet())
        assertEquals(true, rec.more())
        assertEquals(setOf("v6", "v5", "v4", "v3", "v2"), calls.related.toSet() - setOf("v11", "v10", "v9", "v8", "v7"))
        val after = rec.load().recommendations.map { it.item.videoId }
        assertEquals(after.size, after.toSet().size)
        assertTrue(after.toSet().containsAll(first))
        assertEquals(first.size + 15, after.size)
        assertEquals(true, rec.more())
        assertEquals(false, rec.more())
        assertEquals(false, rec.more())
    }
}
