package it.micheledg.materialious.player.captions

import it.micheledg.materialious.network.BackendClient
import it.micheledg.materialious.player.chapters.Chapters
import it.micheledg.materialious.player.playback.captionTracks
import it.micheledg.materialious.player.playback.defaultAudioTrackId
import it.micheledg.materialious.player.playback.shortDescription
import it.micheledg.materialious.player.playback.title
import it.micheledg.materialious.sabr.PlayerResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private fun live(name: String): String =
    LiveCaptionFixturesTest::class.java.getResourceAsStream("/fixtures/live/$name")!!.use { it.readBytes().decodeToString() }

/** Fixtures recorded from one real in-app load (scrubbed): a talk with uploaded and automatic English captions and chapters. */
class LiveCaptionFixturesTest {
    private val response = PlayerResponse.parse(live("player-aircAruvnKk.scrubbed.json"))

    @Test
    fun `the player response gives title, tracks and the spoken language`() {
        assertEquals("But what is a neural network? | Deep learning chapter 1", response.title)
        val tracks = response.captionTracks
        assertTrue(tracks.any { it.languageCode == "en" && !it.isAuto })
        assertTrue(tracks.any { it.languageCode == "en" && it.isAuto })
        assertEquals("en", CaptionRules.spokenLanguage(tracks))
        // English video, English captions: the uploaded track wins over the automatic one.
        val choice = CaptionRules.DEFAULT.choose("en", tracks) as CaptionChoice.Track
        assertFalse(choice.track.isAuto)
    }

    @Test
    fun `the description has chapters`() {
        val chapters = Chapters.fromDescription(response.shortDescription, 1_120_000)
        assertTrue("chapters: ${chapters.list.size}", chapters.list.size >= 5)
        assertEquals("Introduction example", chapters.at(10_000)?.title)
    }

    @Test
    fun `automatic captions roll word by word in two lines`() {
        val timeline = CaptionTimeline(CaptionParser.parse(live("captions-asr-en.json3")))
        assertTrue(timeline.linesAt(1_000).isEmpty())
        assertEquals(listOf("This"), timeline.linesAt(4_300))
        assertEquals(listOf("This is a three."), timeline.linesAt(5_100))
        // The second line starts while the first stays.
        val later = timeline.linesAt(8_000)
        assertEquals(2, later.size)
        assertTrue(later[0].startsWith("This is a three. It's sloppily written"))
        assertTrue(later[1].startsWith("and rendered"))
        for (t in 4_000L..60_000L step 250) {
            val lines = timeline.linesAt(t)
            assertTrue("at $t: $lines", lines.size <= 2)
            assertTrue("at $t: $lines", lines.all { it.length <= 60 })
        }
    }

    @Test
    fun `uploaded captions show whole cues`() {
        val timeline = CaptionTimeline(CaptionParser.parse(live("captions-en.json3")))
        // 86 characters do not fit one line of 42: two lines, never more.
        assertEquals(listOf("It's sloppily written and rendered at an", "extremely low resolution of 28x28 pixels,"), timeline.linesAt(7_000))
        assertTrue(timeline.linesAt(1_000).isEmpty())
    }

    @Test
    fun `a dubbed Italian video lists English automatic captions first but is Italian and gets none by default`() {
        val dubbed = PlayerResponse.parse(live("player-hoUmjFI3QFA.scrubbed.json"))
        val tracks = dubbed.captionTracks
        assertEquals(listOf("en", "it"), tracks.map { it.languageCode })
        assertTrue(tracks.all { it.isAuto })
        // The first automatic track is the dub's; the audio that plays is the original, Italian.
        val spoken = CaptionRules.spokenLanguage(tracks, dubbed.defaultAudioTrackId)
        assertEquals("it", spoken)
        assertEquals(CaptionChoice.Off, CaptionRules.DEFAULT.choose(spoken, tracks))
        // Switching captions on by hand shows what is said.
        assertEquals("it", (CaptionRules.DEFAULT.pick(spoken, tracks) as CaptionChoice.Track).track.languageCode)
    }
}
