package it.micheledg.materialious.player.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SponsorBlockTest {
    private val answer = """[
        {"category":"sponsor","actionType":"skip","segment":[10.5,20],"UUID":"a","videoDuration":100},
        {"category":"intro","actionType":"skip","segment":[0,5],"UUID":"b"},
        {"category":"poi_highlight","actionType":"poi","segment":[50,50],"UUID":"c"},
        {"category":"selfpromo","actionType":"mute","segment":[60,70],"UUID":"d"}
    ]"""

    @Test fun `parse keeps skip actions in time order`() {
        val s = SponsorBlockApi.parse(answer)
        assertEquals(listOf("b", "a"), s.map { it.uuid })
        assertEquals(10_500L, s[1].startMs)
        assertEquals(20_000L, s[1].endMs)
    }

    @Test fun `parse of garbage is empty`() {
        assertTrue(SponsorBlockApi.parse("Not Found").isEmpty())
        assertTrue(SponsorBlockApi.parse("{}").isEmpty())
    }

    @Test fun `categories follow the web document`() {
        val m = SponsorBlockPrefs.categoriesFrom("""{"sponsor":"automatic","intro":"manual","outro":"timeline"}""")
        assertEquals(mapOf("sponsor" to SkipMode.AUTOMATIC, "intro" to SkipMode.MANUAL), m)
        assertEquals(SponsorBlockPrefs.DEFAULT_CATEGORIES, SponsorBlockPrefs.categoriesFrom(null))
        assertEquals(SponsorBlockPrefs.DEFAULT_CATEGORIES, SponsorBlockPrefs.categoriesFrom("oops"))
        assertTrue(SponsorBlockPrefs.categoriesFrom("{}").isEmpty())
    }

    @Test fun `an automatic segment is skipped once and undo returns to its start`() {
        val k = SponsorSkipper(SponsorBlockApi.parse(answer), mapOf("sponsor" to SkipMode.AUTOMATIC))
        assertNull(k.check(5_000))
        val a = k.check(10_600) as SkipAction.Skip
        assertEquals(20_000L, a.segment.endMs)
        assertNull(k.check(10_900))
        assertEquals(10_500L, k.undo())
        assertNull(k.check(10_600))
        assertNull(k.check(15_000))
        // An undone segment stays left alone for the rest of the video, leaving and coming back included.
        assertNull(k.check(30_000))
        assertNull(k.check(10_600))
    }

    @Test fun `a manual segment is offered once`() {
        val k = SponsorSkipper(SponsorBlockApi.parse(answer), mapOf("intro" to SkipMode.MANUAL))
        assertTrue(k.check(100) is SkipAction.Offer)
        assertNull(k.check(2_000))
        assertNull(k.undo())
    }

    @Test fun `categories not chosen are left alone`() {
        assertNull(SponsorSkipper(SponsorBlockApi.parse(answer), emptyMap()).check(12_000))
    }

    @Test fun `the skip button shows for the whole of a manual segment and nowhere else`() {
        val k = SponsorSkipper(SponsorBlockApi.parse(answer), mapOf("intro" to SkipMode.MANUAL, "sponsor" to SkipMode.AUTOMATIC))
        assertNull(k.manualAt(5_000))
        assertEquals("b", k.manualAt(100)?.uuid)
        assertEquals("b", k.manualAt(4_900)?.uuid)
        assertNull(k.manualAt(5_000))
        // An automatic category never offers a button.
        assertNull(k.manualAt(12_000))
    }
}
