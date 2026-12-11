package it.micheledg.materialious.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ShareLinksTest {
    @Test fun plainVideo() = assertEquals("https://www.youtube.com/watch?v=abc", ShareLinks.video("abc"))
    @Test fun videoAtTime() = assertEquals("https://www.youtube.com/watch?v=abc&t=42", ShareLinks.video("abc", 42))
    @Test fun zeroTimeIsPlain() = assertEquals("https://www.youtube.com/watch?v=abc", ShareLinks.video("abc", 0))
    @Test fun channel() = assertEquals("https://www.youtube.com/channel/UCx", ShareLinks.channel("UCx"))
    @Test fun playlist() = assertEquals("https://www.youtube.com/playlist?list=PL1", ShareLinks.playlist("PL1"))
}
