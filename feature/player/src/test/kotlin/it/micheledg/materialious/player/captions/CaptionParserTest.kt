package it.micheledg.materialious.player.captions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptionParserTest {
    private val asr = """
        {"wireMagic":"pb3","events":[
          {"tStartMs":0,"dDurationMs":4080,"id":1,"wpWinPosId":1,"wsWinStyleId":1},
          {"tStartMs":240,"dDurationMs":3840,"wWinId":1,"segs":[
            {"utf8":"this","acAsrConf":0},{"utf8":" is","tOffsetMs":320,"acAsrConf":0},{"utf8":" a","tOffsetMs":560},{"utf8":" test","tOffsetMs":800}]},
          {"tStartMs":2400,"dDurationMs":10,"wWinId":1,"aAppend":1,"segs":[{"utf8":"\n"}]}
        ]}
    """.trimIndent()

    @Test
    fun `json3 words get absolute times from tStartMs and tOffsetMs`() {
        val events = CaptionParser.parseJson3(asr)
        // The first event has no segs and is dropped.
        assertEquals(2, events.size)
        val words = events[0].segments
        assertEquals(listOf("this", " is", " a", " test"), words.map { it.text })
        assertEquals(listOf(240L, 560L, 800L, 1040L), words.map { it.startMs })
        assertEquals(4080L, events[0].endMs)
        assertTrue(events[0].hasWordTimings)
    }

    @Test
    fun `an uploaded cue has no word timings`() {
        val cue = """{"events":[{"tStartMs":1000,"dDurationMs":2000,"segs":[{"utf8":"Hello there"}]}]}"""
        val events = CaptionParser.parse(cue)
        assertFalse(events.single().hasWordTimings)
        assertEquals(3000L, events.single().endMs)
    }

    @Test
    fun `srv3 words keep their timings and entities are decoded`() {
        val srv3 = """<?xml version="1.0" encoding="utf-8" ?><timedtext format="3"><body>
            <p t="240" d="3840" w="1"><s>rock</s><s t="400" ac="0">&amp;</s><s t="640">roll&#39;s</s></p>
            <p t="5000" d="1000">plain &lt;cue&gt;<br/>second line</p></body></timedtext>"""
        val events = CaptionParser.parse(srv3)
        assertEquals(2, events.size)
        assertEquals(listOf(240L, 640L, 880L), events[0].segments.map { it.startMs })
        assertEquals(listOf("rock", "&", "roll's"), events[0].segments.map { it.text })
        assertEquals("plain <cue>\nsecond line", events[1].segments.single().text)
    }

    @Test
    fun `json3 address replaces an existing format and adds the translation`() {
        val t = CaptionTrackInfo("https://www.youtube.com/api/timedtext?v=abc&lang=it&fmt=srv3", "it", "Italian", false, true, translatedTo = "en")
        assertEquals("https://www.youtube.com/api/timedtext?v=abc&lang=it&fmt=json3&tlang=en", t.json3Url())
        assertEquals("https://x/t?v=1&fmt=json3", CaptionTrackInfo("https://x/t?v=1", "en", "", false, false).json3Url())
    }
}
