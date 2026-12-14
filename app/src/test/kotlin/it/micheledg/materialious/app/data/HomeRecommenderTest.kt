package it.micheledg.materialious.app.data

import it.micheledg.materialious.data.HistoryEntry
import it.micheledg.materialious.data.VideoItem
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeRecommenderTest {
    private fun entry(id: String, watchedAt: Long, progress: Int = 0, length: Int = 600) =
        HistoryEntry(id, id, "A", "UC", "", length, progress, watchedAt)

    private fun item(id: String) = VideoItem(videoId = id, title = id, authorId = "UC$id")

    private class Calls { val related = mutableListOf<String>(); var popular = 0; var trending = 0; var clock = 0L }

    private fun recommender(
        calls: Calls,
        history: List<HistoryEntry>,
        related: (String) -> List<VideoItem> = { listOf(item("$it-1"), item("$it-2"), item("$it-3")) },
        popular: () -> List<VideoItem> = { listOf(item("pop")) },
        trending: () -> List<VideoItem> = { listOf(item("trend")) },
    ) = HomeRecommender(
        history = { history },
        related = { calls.related += it; related(it) },
        popular = { calls.popular++; popular() },
        trending = { calls.trending++; trending() },
        clock = { calls.clock },
    )

    @Test fun `the last five videos watched seed it, newest first, one from each in turn`() = runTest {
        val calls = Calls()
        val history = (1..8).map { entry("v$it", watchedAt = it.toLong()) }
        val out = recommender(calls, history).load()
        assertEquals(setOf("v8", "v7", "v6", "v5", "v4"), calls.related.toSet())
        assertEquals(listOf("v8-1", "v7-1", "v6-1", "v5-1", "v4-1", "v8-2"), out.recommendations.map { it.item.videoId }.take(6))
        assertEquals(0, calls.popular)
    }

    @Test fun `what was watched to ninety percent is marked and everything in the history is seen`() = runTest {
        val history = listOf(entry("done", 3, progress = 540), entry("half", 2, progress = 300), entry("fresh", 1))
        val out = recommender(Calls(), history).load()
        assertEquals(setOf("done"), out.watched)
        assertEquals(setOf("done", "half", "fresh"), out.seen)
    }

    @Test fun `with no history popular stands in, and trending when popular is switched off`() = runTest {
        val calls = Calls()
        assertEquals(listOf("pop"), recommender(calls, emptyList()).load().recommendations.map { it.item.videoId })
        val off = recommender(Calls(), emptyList(), popular = { throw java.io.IOException("403") })
        assertEquals(listOf("trend"), off.load().recommendations.map { it.item.videoId })
    }

    @Test fun `a seed that fails does not take the others down`() = runTest {
        val history = listOf(entry("bad", 2), entry("good", 1))
        val out = recommender(Calls(), history, related = { if (it == "bad") throw java.io.IOException("x") else listOf(item("g")) }).load()
        assertEquals(listOf("g"), out.recommendations.map { it.item.videoId })
    }

    @Test fun `every source failing leaves Home with just its subscriptions`() = runTest {
        val out = recommender(Calls(), listOf(entry("a", 1)), related = { throw java.io.IOException() }, popular = { throw java.io.IOException() }, trending = { throw java.io.IOException() }).load()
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
            popular = { emptyList() }, trending = { emptyList() },
            takeoutChannels = { listOf("UCa", "UCb") },
            channelLatest = { id -> (1..7).map { VideoItem(videoId = "$id-$it", authorId = id) } },
            clock = { 0L },
        )
        val out = rec.load().recommendations
        assertEquals(listOf("UCa-1", "UCb-1", "rel-1", "UCa-2"), out.take(4).map { it.item.videoId })
        assertEquals(5 + 5 + 1, out.size)
        assertEquals(it.micheledg.materialious.feed.Source.TakeoutChannel, out.first().source)
        assertEquals(it.micheledg.materialious.feed.Source.RelatedRecent, out[2].source)
    }

    @Test fun `a failing takeout source leaves the rest alone`() = runTest {
        val rec = HomeRecommender(
            history = { listOf(entry("v1", 1)) }, related = { listOf(item("rel-1")) },
            popular = { emptyList() }, trending = { emptyList() },
            takeoutChannels = { error("offline") }, clock = { 0L },
        )
        assertEquals(listOf("rel-1"), rec.load().recommendations.map { it.item.videoId })
    }

    @Test fun `invalidate picks the takeout channels again, the lists behind them stay cached`() = runTest {
        var channels = emptyList<String>()
        var fetches = 0
        val rec = HomeRecommender(
            history = { listOf(entry("v1", 1)) }, related = { listOf(item("rel-1")) },
            popular = { emptyList() }, trending = { emptyList() },
            takeoutChannels = { channels },
            channelLatest = { id -> fetches++; listOf(VideoItem(videoId = "$id-1", authorId = id)) },
            clock = { 0L },
        )
        assertEquals(listOf("rel-1"), rec.load().recommendations.map { it.item.videoId })
        channels = listOf("UCa")
        assertEquals(listOf("rel-1"), rec.load().recommendations.map { it.item.videoId })
        rec.invalidate()
        assertEquals(listOf("UCa-1", "rel-1"), rec.load().recommendations.map { it.item.videoId })
        rec.invalidate(); rec.load()
        assertEquals(1, fetches)
    }

    @Test fun `more adds the next older seeds, once, and says when there is nothing left`() = runTest {
        val calls = Calls()
        val history = (1..8).map { entry("v$it", watchedAt = it.toLong()) }
        val rec = recommender(calls, history)
        assertEquals(false, rec.more())
        val first = rec.load().recommendations.map { it.item.videoId }.toSet()
        assertEquals(true, rec.more())
        assertEquals(setOf("v3", "v2", "v1"), calls.related.toSet() - setOf("v8", "v7", "v6", "v5", "v4"))
        val after = rec.load().recommendations.map { it.item.videoId }
        assertEquals(after.size, after.toSet().size)
        assertTrue(after.toSet().containsAll(first))
        assertEquals(first.size + 9, after.size)
        assertEquals(false, rec.more())
        assertEquals(false, rec.more())
    }
}
