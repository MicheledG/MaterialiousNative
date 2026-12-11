package it.micheledg.materialious.network

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortRuleTest {
    private fun short(type: String = "shortVideo", title: String = "a video", length: Int = 600, live: Boolean = false, upcoming: Boolean = false, premiere: Long? = null) =
        ShortRule.isShort(type, title, length, live, upcoming, premiere)

    @Test fun `no length is a short`() {
        assertTrue(short(length = 0))
        assertTrue(short(type = "video", length = 0))
    }

    @Test fun `feed items are all tagged shortVideo so the length decides`() {
        assertTrue(short(length = 30))
        assertTrue(short(length = 60))
        assertFalse(short(length = 61))
        assertFalse(short(length = 417))
    }

    @Test fun `a plain short video is kept`() {
        assertFalse(short(type = "video", length = 45))
        assertFalse(short(length = 150))
    }

    @Test fun `a shorts hashtag in the title marks up to three minutes`() {
        assertTrue(short(length = 120, title = "Cat jumps #Shorts"))
        assertTrue(short(type = "video", length = 90, title = "#short cat"))
        assertTrue(short(length = 180, title = "cat (#shorts)"))
        assertFalse(short(length = 181, title = "cat #shorts"))
        assertFalse(short(length = 120, title = "cat #shortsqueeze"))
        assertFalse(short(length = 1200, title = "Full film #shorts"))
    }

    @Test fun `live upcoming and premieres are not shorts`() {
        assertFalse(short(length = 0, live = true))
        assertFalse(short(length = 0, upcoming = true))
        assertFalse(short(type = "stream", length = 0))
        assertFalse(short(length = 0, premiere = 1_800_000_000L))
    }
}
