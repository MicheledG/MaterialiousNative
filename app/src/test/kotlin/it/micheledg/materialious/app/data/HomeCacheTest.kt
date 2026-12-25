package it.micheledg.materialious.app.data

import it.micheledg.materialious.data.VideoItem
import it.micheledg.materialious.feed.HomeHistoryEntry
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
        history = listOf(HomeHistoryEntry("s", "S", "C", 600, 240.0, 5L)),
        shorts = listOf(VideoItem(type = "shortVideo", videoId = "sh1")),
    )

    @Test fun `what Home was built from comes back as it was written`() = runTest {
        val cache = HomeCache(tmp.root.resolve("home/p.json"))
        cache.write(listOf(FeedVideo(videoId = "f1", title = "F1")), signals)
        val back = cache.read()!!
        assertEquals(listOf("f1"), back.feed.map { it.videoId })
        assertEquals("r1", back.signals.recommendations.single().item.videoId)
        assertEquals(Source.RelatedRecent, back.signals.recommendations.single().source)
        assertEquals("seed", back.signals.recommendations.single().seedVideoId)
        assertEquals(signals.history, back.signals.history)
        assertEquals(mapOf("s" to 0.4), back.signals.progress)
        assertEquals(listOf("sh1"), back.signals.shorts.map { it.videoId })
    }

    @Test fun `a missing or broken file is no cache`() = runTest {
        val file = tmp.root.resolve("p.json")
        assertNull(HomeCache(file).read())
        file.writeText("{ not json")
        assertNull(HomeCache(file).read())
    }

    @Test fun `the restored list stands until the first page arrives`() {
        val feed = FeedController(kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined), { it.micheledg.materialious.network.SyncedSettings() }, { FeedSource { emptyList() } })
        feed.restore(listOf(FeedVideo(videoId = "f1")))
        assertEquals(listOf("f1"), feed.state.value.videos.map { it.videoId })
        feed.restore(listOf(FeedVideo(videoId = "other")))
        assertEquals(listOf("f1"), feed.state.value.videos.map { it.videoId })
    }
}
