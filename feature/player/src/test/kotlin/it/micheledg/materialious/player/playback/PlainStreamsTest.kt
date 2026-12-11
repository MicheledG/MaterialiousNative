package it.micheledg.materialious.player.playback

import it.micheledg.materialious.network.PlainAnswer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun answer(): PlainAnswer.Plain =
    PlainStreamsTest::class.java.getResourceAsStream("/fixtures/live/plain-player.json")!!.use { PlainAnswer.parse(it.readBytes().decodeToString()) } as PlainAnswer.Plain

class PlainStreamsTest {
    private val proxy = { url: String -> "https://nas.example/api/proxy/" + java.net.URLEncoder.encode(url, "UTF-8") }

    @Test
    fun `the manifest has one H264 representation per height and the default audio track only`() {
        val streams = PlainStreams.build(answer(), proxy, 1080)!!
        assertEquals(listOf(720, 480, 360, 240), streams.heights)
        assertEquals("en", streams.audioLanguage)
        assertEquals(1_120_000, streams.durationMs)
        val mpd = streams.mpd
        assertTrue(mpd.contains("""<Representation id="298" codecs="avc1.4D4020""""))
        assertTrue(mpd.contains("""<SegmentBase indexRange="740-2967"><Initialization range="0-739"/></SegmentBase>"""))
        // The German dub is not offered: one audio representation.
        assertEquals(1, Regex("<Representation id=\"140\"").findAll(mpd).count())
        assertFalse(mpd.contains("itag%3D249"))
        // Every address goes through the proxy and is XML-safe.
        assertTrue(Regex("<BaseURL>https://nas.example/api/proxy/https%3A%2F%2F[^<]*</BaseURL>").findAll(mpd).count() == 5)
    }

    @Test
    fun `a dubbed video plays its original audio even when the dub is the viewer's default`() {
        val base = answer()
        // Italian original is not the default track; the English dub is.
        val formats = base.formats.map { f ->
            when (f.audioTrackId) {
                "de.3" -> f.copy(audioTrackId = "it.4", audioTrackName = "Italian original", audioIsDefault = false)
                "en-US.4" -> f.copy(audioTrackName = "English (US)", audioIsDefault = true)
                else -> f
            }
        }
        val streams = PlainStreams.build(PlainAnswer.Plain(base.client, formats, base.lengthSeconds, base.captionTracks, base.expiresInSeconds), proxy, 1080)!!
        assertEquals("it", streams.audioLanguage)
    }

    @Test
    fun `the height cap drops taller representations and no pair means no plain playback`() {
        assertEquals(listOf(480, 360, 240), PlainStreams.build(answer(), proxy, 480)!!.heights)
        assertNull(PlainStreams.build(answer(), proxy, 100))
    }
}
