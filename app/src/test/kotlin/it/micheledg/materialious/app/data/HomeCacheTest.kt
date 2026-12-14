package it.micheledg.materialious.app.data

import it.micheledg.materialious.data.VideoItem
import it.micheledg.materialious.feed.PartialWatch
import it.micheledg.materialious.feed.Source
import it.micheledg.materialious.network.FeedVideo
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HomeCacheTest {
    @get:Rule val tmp = TemporaryFolder()

    private val signals = HomeSignals(
        recommendations = listOf(Recommendation(VideoItem(videoId = "r1", title = "R1"), Source.RelatedRecent, "seed")),
        watched = setOf("w"), seen = setOf("w", "s"), progress = mapOf("s" to 0.4),
        partial = listOf(PartialWatch("s", "S", "C", 0.4, 5L)), titles = mapOf("s" to "S"),
    )

    @Test fun `what Home was built from comes back as it was written`() = runTest {
        val cache = HomeCache(tmp.root.resolve("home/p.json"))
        cache.write(listOf(FeedVideo(videoId = "f1", title = "F1")), signals)
        val back = cache.read()!!
        assertEquals(listOf("f1"), back.feed.map { it.videoId })
        assertEquals("r1", back.signals.recommendations.single().item.videoId)
        assertEquals(Source.RelatedRecent, back.signals.recommendations.single().source)
        assertEquals("seed", back.signals.recommendations.single().seedVideoId)
        assertEquals(signals.partial, back.signals.partial)
        assertEquals(signals.seen, back.signals.seen)
    }

    @Test fun `a missing or broken file is no cache`() = runTest {
        val file = tmp.root.resolve("p.json")
        assertNull(HomeCache(file).read())
        file.writeText("{ not json")
        assertNull(HomeCache(file).read())
    }

    @Test fun `the restored list stands until the first page arrives`() {
        val feed = FeedController(kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined), { it.micheledg.materialious.network.SyncedSettings() }, { null })
        feed.restore(listOf(FeedVideo(videoId = "f1")))
        assertEquals(listOf("f1"), feed.state.value.videos.map { it.videoId })
        feed.restore(listOf(FeedVideo(videoId = "other")))
        assertEquals(listOf("f1"), feed.state.value.videos.map { it.videoId })
    }
}
