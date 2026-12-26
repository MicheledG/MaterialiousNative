package it.micheledg.materialious.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ThumbsTest {
    private val list = listOf(
        Thumbnail("maxres", "/vi/abc/maxres.jpg", 1280, 720),
        Thumbnail("maxresdefault", "/vi/abc/maxresdefault.jpg", 1280, 720),
        Thumbnail("sddefault", "/vi/abc/sddefault.jpg", 640, 480),
        Thumbnail("high", "/vi/abc/hqdefault.jpg", 480, 360),
        Thumbnail("medium", "/vi/abc/mqdefault.jpg", 320, 180),
        Thumbnail("default", "/vi/abc/default.jpg", 120, 90),
        Thumbnail("start", "/vi/abc/1.jpg", 168, 94),
    )

    @Test fun `best is the widest still, not the 320 px one`() {
        assertEquals("https://i.example/vi/abc/maxres.jpg", Thumbs.best(list, "https://i.example"))
    }

    @Test fun `best falls back to what the list has`() {
        assertEquals("https://i.example/vi/abc/default.jpg", Thumbs.best(listOf(Thumbnail("default", "/vi/abc/default.jpg", 120, 90)), "https://i.example"))
    }

    private val top = "https://i.example/vi/abc/maxresdefault.jpg"
    private fun names(url: String, px: Int) = Thumbs.candidates(url, px).map { it.substringAfterLast('/') }

    @Test fun `a full width card on a phone asks for the widest still then steps down`() {
        assertEquals(listOf("maxresdefault.jpg", "sddefault.jpg", "hqdefault.jpg", "mqdefault.jpg"), names(top, 1080))
    }

    @Test fun `a 640 px box takes sddefault and a small row takes mqdefault`() {
        assertEquals(listOf("sddefault.jpg", "hqdefault.jpg", "mqdefault.jpg"), names(top, 640))
        assertEquals(listOf("hqdefault.jpg", "mqdefault.jpg"), names(top, 450))
        assertEquals(listOf("mqdefault.jpg"), names(top, 330))
        assertEquals(listOf("mqdefault.jpg"), names(top, 100))
    }

    @Test fun `the address sets the ceiling`() {
        assertEquals(listOf("hqdefault.jpg", "mqdefault.jpg"), names("https://i.example/vi/abc/hqdefault.jpg", 1080))
        assertEquals(listOf("mqdefault.jpg"), names("https://i.example/vi/abc/mqdefault.jpg", 1080))
    }

    @Test fun `a query string and the host survive`() {
        assertEquals(
            listOf("https://i.example/vi/abc/sddefault.jpg?host=x", "https://i.example/vi/abc/hqdefault.jpg?host=x", "https://i.example/vi/abc/mqdefault.jpg?host=x"),
            Thumbs.candidates("https://i.example/vi/abc/maxres.jpg?host=x", 640),
        )
    }

    @Test fun `an address outside the ladder comes back alone`() {
        val dearrow = "https://t.example/api/v1/getThumbnail?videoID=abc&time=12.5"
        assertEquals(listOf(dearrow), Thumbs.candidates(dearrow, 1080))
    }

    @Test fun `a full screen Short takes the cover in its own shape, a small one the landscape still`() {
        fun names(w: Int, h: Int) = Thumbs.portrait("https://i.example/vi/abc/maxres.jpg", w, h).map { it.substringAfterLast('/') }
        assertEquals(listOf("oardefault.jpg", "maxresdefault.jpg"), names(1080, 1920).take(2))
        // A cell of the grid: the middle of the landscape one is as sharp.
        assertEquals("maxresdefault.jpg", names(359, 638).first())
        assertEquals("sddefault.jpg", names(220, 391).first())
        assertEquals(listOf("https://t.example/x.webp"), Thumbs.portrait("https://t.example/x.webp", 1080, 1920))
    }
}
