package it.micheledg.materialious.player.captions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptionTimelineTest {
    private fun words(start: Long, vararg text: String, step: Long = 300) =
        CaptionEvent(start, start + step * text.size, text.mapIndexed { i, w -> CaptionSegment(start + i * step, w) })

    @Test
    fun `words appear one by one as they are spoken`() {
        val t = CaptionTimeline(listOf(words(1000, "so", "now", "we", "begin")))
        assertTrue(t.linesAt(500).isEmpty())
        assertEquals(listOf("so"), t.linesAt(1000))
        assertEquals(listOf("so now"), t.linesAt(1350))
        assertEquals(listOf("so now we begin"), t.linesAt(1950))
    }

    @Test
    fun `at most two lines show and the oldest scrolls off`() {
        // 9 chars per line max: "aaaa bbbb" is one line, the next word starts the second, then the third.
        val t = CaptionTimeline(listOf(words(0, "aaaa", "bbbb", "cccc", "dddd", "eeee", "ffff")), maxCharsPerLine = 9)
        assertEquals(listOf("aaaa bbbb"), t.linesAt(300))
        assertEquals(listOf("aaaa bbbb", "cccc"), t.linesAt(600))
        assertEquals(listOf("aaaa bbbb", "cccc dddd"), t.linesAt(900))
        // The third line starts: the first one is gone.
        assertEquals(listOf("cccc dddd", "eeee"), t.linesAt(1200))
        assertEquals(listOf("cccc dddd", "eeee ffff"), t.linesAt(1500))
    }

    @Test
    fun `a long silence clears the text and starts a fresh paragraph`() {
        val t = CaptionTimeline(listOf(words(0, "hello", "world"), words(10_000, "again")))
        assertEquals(listOf("hello world"), t.linesAt(400))
        assertTrue(t.linesAt(5_000).isEmpty())
        // The new paragraph is not shown below the old line.
        assertEquals(listOf("again"), t.linesAt(10_000))
    }

    @Test
    fun `an explicit line break from the source starts a new line`() {
        val t = CaptionTimeline(
            listOf(
                CaptionEvent(0, 2000, listOf(CaptionSegment(0, "one"), CaptionSegment(300, "\n"), CaptionSegment(600, "two"))),
            ),
        )
        assertEquals(listOf("one", "two"), t.linesAt(700))
    }

    @Test
    fun `uploaded captions show each cue whole for its duration`() {
        val t = CaptionTimeline(
            listOf(
                CaptionEvent(1000, 3000, listOf(CaptionSegment(1000, "Hello\nthere"))),
                CaptionEvent(4000, 5000, listOf(CaptionSegment(4000, "Bye"))),
            ),
        )
        assertTrue(t.linesAt(999).isEmpty())
        assertEquals(listOf("Hello", "there"), t.linesAt(1000))
        assertTrue(t.linesAt(3500).isEmpty())
        assertEquals(listOf("Bye"), t.linesAt(4500))
    }

    @Test
    fun `seeking back shows the text of that time`() {
        val t = CaptionTimeline(listOf(words(0, "first", "line"), words(5_000, "second")))
        assertEquals(listOf("second"), t.linesAt(5_100))
        assertEquals(listOf("first line"), t.linesAt(400))
    }

    @Test
    fun `an empty document is empty`() {
        assertTrue(CaptionTimeline(emptyList()).isEmpty)
        assertTrue(CaptionTimeline(emptyList()).linesAt(0).isEmpty())
    }
}
