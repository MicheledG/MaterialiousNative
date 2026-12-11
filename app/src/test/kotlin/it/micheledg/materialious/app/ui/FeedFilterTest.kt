package it.micheledg.materialious.app.ui

import it.micheledg.materialious.network.FeedVideo
import org.junit.Assert.assertEquals
import org.junit.Test

class FeedFilterTest {
    private val now = 1_800_000_000L
    private val fresh = FeedVideo(videoId = "a", lengthSeconds = 600, published = now - 3_600)
    private val old = FeedVideo(videoId = "b", lengthSeconds = 600, published = now - 3 * 86_400)
    private val short = FeedVideo(type = "shortVideo", videoId = "c", lengthSeconds = 30, published = now - 100)
    private val live = FeedVideo(videoId = "d", liveNow = true, published = now - 100)
    private val soon = FeedVideo(videoId = "e", isUpcoming = true)
    private val all = listOf(fresh, old, short, live, soon)

    private fun ids(f: FeedFilter) = all.filter { f.accepts(it, now) }.map { it.videoId }

    @Test fun eachChipKeepsItsOwn() {
        assertEquals(listOf("a", "b", "c", "d", "e"), ids(FeedFilter.All))
        assertEquals(listOf("a", "c", "d"), ids(FeedFilter.Today))
        assertEquals(listOf("a", "b"), ids(FeedFilter.Videos))
        assertEquals(listOf("c"), ids(FeedFilter.Shorts))
        assertEquals(listOf("d", "e"), ids(FeedFilter.Live))
    }
}
