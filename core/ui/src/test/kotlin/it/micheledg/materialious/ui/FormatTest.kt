package it.micheledg.materialious.ui

import it.micheledg.materialious.data.Fixtures
import it.micheledg.materialious.data.SearchItem
import it.micheledg.materialious.data.VideoItem
import it.micheledg.materialious.network.BackendException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FormatTest {
    private val instance = "https://yt.example"

    private fun video(block: (VideoItem) -> VideoItem = { it }) =
        block(VideoItem(videoId = "v", title = "T", author = "A", authorId = "UC", lengthSeconds = 125, viewCount = 1_234_567, publishedText = "3 days ago"))

    @Test fun computedRelativeTimesUseTheSingularForOne() {
        val now = 1_800_000_000_000L
        val hour = VideoCardModel.publishedLabel("", now / 1000 - 3600, now)
        val two = VideoCardModel.publishedLabel("", now / 1000 - 7200, now)
        assertTrue(hour, hour.startsWith("1 hr"))
        assertTrue(two, two.startsWith("2 hr"))
        assertTrue(VideoCardModel.publishedLabel("", now / 1000 - 86_400, now).startsWith("1 day") || VideoCardModel.publishedLabel("", now / 1000 - 86_400, now).startsWith("Yesterday"))
    }

    @Test fun clockFormatsMinutesAndHours() {
        assertEquals("0:05", VideoCardModel.clock(5))
        assertEquals("2:05", VideoCardModel.clock(125))
        assertEquals("1:02:03", VideoCardModel.clock(3723))
    }

    @Test fun compactCounts() {
        assertEquals("999", compactCount(999, Locale.US))
        assertEquals("1.2K", compactCount(1234, Locale.US))
        assertEquals("12K", compactCount(12_345, Locale.US))
        assertEquals("3K", compactCount(3_000, Locale.US))
        assertEquals("9.9K", compactCount(9_990, Locale.US))
        assertEquals("3.4M", compactCount(3_400_000, Locale.US))
    }

    @Test fun aCardAlwaysCarriesThePublishDate() {
        assertEquals("3 days ago", VideoCardModel.from(video(), instance).published)
        // No text from the server: computed from the epoch.
        val now = 1_800_000_000_000L
        val m = VideoCardModel.from(video { it.copy(publishedText = "", published = now / 1000 - 3 * 86_400) }, instance, now)
        assertTrue(m.published, m.published.contains("3") && m.published.isNotBlank())
        assertEquals("", VideoCardModel.from(video { it.copy(publishedText = "", published = 0) }, instance).published)
    }

    @Test fun everySearchFixtureVideoHasADate() {
        val videos = Fixtures.searchAll.filterIsInstance<SearchItem.Video>().map { VideoCardModel.from(it.video, instance) }
        assertTrue(videos.isNotEmpty())
        assertTrue(videos.all { it.published.isNotBlank() })
    }

    @Test fun liveAndUpcomingHaveNoDurationAndLiveNoDate() {
        val live = VideoCardModel.from(video { it.copy(liveNow = true, lengthSeconds = 0) }, instance)
        assertTrue(live.live); assertNull(live.duration); assertEquals("", live.published)
        val up = VideoCardModel.from(video { it.copy(isUpcoming = true, lengthSeconds = 0, viewCount = 5) }, instance)
        assertTrue(up.upcoming); assertNull(up.duration); assertNull(up.views)
    }

    @Test fun viewsFallBackToTheServersText() {
        val m = VideoCardModel.from(video { it.copy(viewCount = null, viewCountText = "4.1M views") }, instance)
        assertNull(m.views); assertEquals("4.1M views", m.viewsText)
        assertEquals("", VideoCardModel.from(video(), instance).viewsText)
    }

    @Test fun failuresMapToTheirKinds() {
        assertEquals(ProblemKind.Unauthorized, problemOf(BackendException("x", 403)))
        assertEquals(ProblemKind.Server, problemOf(BackendException("x", 500)))
        assertEquals(ProblemKind.Generic, problemOf(BackendException("x", 404)))
        assertEquals(ProblemKind.Network, problemOf(IOException("x")))
        assertEquals(ProblemKind.Generic, problemOf(IllegalStateException()))
    }

    @Test fun relatedVideosKeepTheirMissingDateEmpty() {
        val related = Fixtures.video.recommendedVideos.map { VideoCardModel.from(it, instance) }
        assertTrue(related.all { it.published.isEmpty() })
        assertTrue(related.all { it.viewsText.isNotEmpty() || it.views != null })
    }
}
