package it.micheledg.materialious.player.captions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Segments as YouTube's automatic captions send them: a leading space per word, punctuation as segments of its own. */
class CaptionTextTest {
    private fun ev(start: Long, end: Long, vararg segs: Pair<Long, String>) =
        CaptionEvent(start, end, segs.map { CaptionSegment(start + it.first, it.second) })

    private fun roll(events: List<CaptionEvent>, t: Long, maxChars: Int = 42, rollCues: Boolean = false) =
        CaptionTimeline(events, rollCues = rollCues).linesAt(t, maxChars)

    @Test
    fun `punctuation and apostrophes join the word before them`() {
        val e = ev(0, 6000, 0L to "Okay", 400L to ".", 800L to " So", 1200L to ",", 1500L to " yesterday", 2000L to " in", 2300L to " the", 2500L to " Senate", 3000L to "?", 3300L to " don", 3500L to "'t", 3800L to " know", 4000L to " l'", 4200L to "amico")
        assertEquals(listOf("Okay. So, yesterday in the Senate?", "don't know l'amico"), roll(listOf(e), 4_300, 36))
    }

    @Test
    fun `no space is ever inserted before punctuation even when the segments carry none`() {
        val e = ev(0, 3000, 0L to "Friday", 300L to " ,", 600L to " December", 900L to " 11th", 1200L to " .", 1500L to " Here")
        val text = roll(listOf(e), 1_600).joinToString(" ")
        assertEquals("Friday, December 11th. Here", text)
        assertTrue(!Regex("\\s[,.!?:;]").containsMatchIn(text))
    }

    @Test
    fun `a cue that holds only punctuation is not shown`() {
        val dot = CaptionEvent(1_000, 3_500, listOf(CaptionSegment(1_000, ".")))
        assertTrue(roll(listOf(dot), 2_000, rollCues = true).isEmpty())
        val upload = CaptionTimeline(listOf(dot))
        assertTrue(upload.isEmpty)
        // After words, a lone mark is glued to the last word instead.
        val words = ev(0, 2_000, 0L to "That", 300L to " is", 600L to " it")
        val mark = CaptionEvent(900, 3_500, listOf(CaptionSegment(900, ".")))
        assertEquals(listOf("That is it."), roll(listOf(words, mark), 1_000))
    }

    @Test
    fun `a speaker change starts a new line and keeps its marker`() {
        val e = ev(0, 5000, 0L to "Yes", 300L to ".", 600L to " >>", 900L to " No", 1200L to " way")
        assertEquals(listOf("Yes.", ">> No way"), roll(listOf(e), 1_300))
    }

    @Test
    fun `never more than two lines and none longer than the line length`() {
        val segs = (0 until 60).map { i -> (i * 300L) to " word$i" }.toTypedArray()
        val e = ev(0, 20_000, *segs)
        for (maxChars in listOf(18, 24, 32, 42, 56)) {
            val t = CaptionTimeline(listOf(e))
            for (time in 0L..19_000L step 100) {
                val lines = t.linesAt(time, maxChars)
                assertTrue("at $time $lines", lines.size <= 2)
                assertTrue("at $time width $maxChars $lines", lines.all { it.length <= maxChars })
            }
        }
    }

    @Test
    fun `a longer line length packs more words on a line`() {
        val e = ev(0, 6000, 0L to "alpha", 300L to " beta", 600L to " gamma", 900L to " delta", 1200L to " epsilon")
        assertEquals(listOf("alpha beta gamma delta epsilon"), roll(listOf(e), 1_300, 56))
        assertEquals(listOf("alpha beta gamma", "delta epsilon"), roll(listOf(e), 1_300, 18))
    }

    @Test
    fun `lines roll up as words arrive instead of the block changing`() {
        val segs = (0 until 12).map { i -> (i * 400L) to " abcdef$i" }.toTypedArray()
        val e = ev(0, 6000, *segs)
        val t = CaptionTimeline(listOf(e))
        var previous = emptyList<String>()
        var changes = 0
        for (time in 0L..4_800L step 100) {
            val lines = t.linesAt(time, 20)
            if (lines != previous) changes++
            previous = lines
        }
        // One change per word at least: the text grows word by word.
        assertTrue("$changes", changes >= 12)
    }

    @Test
    fun `a machine translation without word timings rolls too and stays within two lines`() {
        val cue = CaptionEvent(0, 8_000, listOf(CaptionSegment(0, "So , yesterday in the Senate Meloni spoke for the usual hour about the budget and more")))
        val t = CaptionTimeline(listOf(cue), rollCues = true)
        var maxSeen = 0
        for (time in 0L..9_000L step 200) {
            val lines = t.linesAt(time, 28)
            maxSeen = maxOf(maxSeen, lines.size)
            assertTrue("$lines", lines.all { it.length <= 28 })
        }
        assertEquals(2, maxSeen)
        // The stray space before the comma is gone and the words arrive over the cue's duration.
        assertEquals(listOf("So, yesterday"), t.linesAt(900, 28).take(1).map { it.take(13) })
        assertTrue(t.linesAt(100, 28).single().length < t.linesAt(7_000, 28).joinToString(" ").length)
    }

    @Test
    fun `an uploaded cue longer than two lines is paged across its duration`() {
        val cue = CaptionEvent(0, 6_000, listOf(CaptionSegment(0, "one two three four five six seven eight nine ten eleven twelve")))
        val t = CaptionTimeline(listOf(cue))
        val first = t.linesAt(100, 14)
        val last = t.linesAt(5_900, 14)
        assertEquals(2, first.size)
        assertTrue(last.size <= 2)
        assertTrue(first != last)
    }
}
