package it.micheledg.materialious.app.ui

import it.micheledg.materialious.network.FeedVideo
import it.micheledg.materialious.network.Thumbnail
import java.util.Locale
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoCardModelTest {
    private val instance = "https://yt.example.org"
    private val thumbs = listOf(
        Thumbnail("maxres", "/vi/v1/maxres.jpg", 1280, 720),
        Thumbnail("medium", "/vi/v1/mqdefault.jpg", 320, 180),
        Thumbnail("default", "/vi/v1/default.jpg", 120, 90),
    )

    @Test
    fun `a card shows title, channel, compact views and the age`() {
        val m = VideoCardModel.from(
            FeedVideo(videoId = "v1", title = "T", author = "A", lengthSeconds = 3725, viewCount = 12_345, publishedText = "2 days ago", videoThumbnails = thumbs),
            instance, Locale.US,
        )
        assertEquals("1:02:05", m.duration)
        assertEquals("12K", m.viewsCompact)
        assertEquals("2 days ago", m.published)
        assertEquals("https://yt.example.org/vi/v1/mqdefault.jpg", m.thumbnailUrl)
    }

    @Test
    fun `counts are compact`() {
        assertEquals("999", VideoCardModel.compactCount(999, Locale.US))
        assertEquals("1.2K", VideoCardModel.compactCount(1_234, Locale.US))
        assertEquals("3.4M", VideoCardModel.compactCount(3_400_000, Locale.US))
        assertEquals("1,5K", VideoCardModel.compactCount(1_500, Locale.ITALY))
    }

    @Test
    fun `live and upcoming items have no duration and no view count while upcoming`() {
        val live = VideoCardModel.from(FeedVideo(videoId = "l", liveNow = true, lengthSeconds = 0, viewCount = 5), instance, Locale.US)
        assertNull(live.duration)
        assertEquals(true, live.live)
        val soon = VideoCardModel.from(FeedVideo(videoId = "u", isUpcoming = true, viewCount = 0), instance, Locale.US)
        assertNull(soon.viewsCompact)
    }

    @Test
    fun `avatars come only where the API gives them and the setting allows`() {
        val v = FeedVideo(videoId = "v", authorThumbnails = listOf(Thumbnail(url = "//yt3.ggpht.com/a=s48", width = 48, height = 48), Thumbnail(url = "/ggpht/a=s100", width = 100, height = 100)))
        assertEquals("https://yt.example.org/ggpht/a=s100", VideoCardModel.from(v, instance).avatarUrl)
        val relative = FeedVideo(videoId = "w", authorThumbnails = listOf(Thumbnail(url = "//yt3.ggpht.com/a=s48", width = 48, height = 48)))
        assertEquals("https://yt3.ggpht.com/a=s48", VideoCardModel.from(relative, instance).avatarUrl)
        assertNull(VideoCardModel.from(v, instance, showAvatars = false).avatarUrl)
        assertNull(VideoCardModel.from(FeedVideo(videoId = "x"), instance).avatarUrl)
    }

    @Test
    fun `an Invidious feed item with fields we do not model still parses`() {
        val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
        val v = json.decodeFromString(FeedVideo.serializer(), """{"type":"video","videoId":"abc","title":"x","author":"y","authorId":"UC","authorUrl":"/channel/UC","lengthSeconds":10,"viewCount":null,"viewCountText":"1","descriptionHtml":"<b>","premium":false,"videoThumbnails":[]}""")
        assertEquals("abc", v.videoId)
    }
}
