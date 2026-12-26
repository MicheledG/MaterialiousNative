package it.micheledg.materialious.network

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private fun fixture(): String =
    PlainPlayerTest::class.java.getResourceAsStream("/fixtures/plain-player.json")!!.use { it.readBytes().decodeToString() }

class PlainPlayerTest {
    @Test
    fun `a plain answer lists streams with their byte ranges and the default audio track`() {
        val answer = PlainAnswer.parse(fixture()) as PlainAnswer.Plain
        assertEquals("VISIONOS", answer.client)
        assertEquals(1120, answer.lengthSeconds)
        val video = answer.formats.first { it.itag == 298 }
        assertTrue(video.isVideo)
        assertEquals(720, video.height)
        assertEquals(ByteSpan(0, 739), video.init)
        assertEquals(ByteSpan(740, 2967), video.index)
        val audio = answer.formats.filter { it.itag == 140 }
        assertEquals(listOf("de.3", "en-US.4"), audio.mapNotNull { it.audioTrackId }.sorted())
        assertEquals("en-US.4", audio.single { it.audioIsDefault }.audioTrackId)
        assertEquals("en", answer.captionTracks.single()["languageCode"].toString().trim('"'))
    }

    @Test
    fun `a sabr answer carries its reason`() {
        val answer = PlainAnswer.parse("""{"source":"sabr","reason":"walled"}""") as PlainAnswer.Sabr
        assertEquals("walled", answer.reason)
        assertTrue(PlainAnswer.parse("""{"source":"plain","formats":[]}""") is PlainAnswer.Sabr)
    }

    @Test
    fun `a live carries its playlist and its names, a scheduled video its reason`() {
        val live = PlainAnswer.parse(
            """{"source":"sabr","reason":"live","live":{"client":"VISIONOS","hlsUrl":"https://manifest.googlevideo.com/x"},"details":{"title":"On air","author":"A channel"}}""",
        ) as PlainAnswer.Sabr
        assertEquals("https://manifest.googlevideo.com/x", live.liveUrl)
        assertEquals("On air", live.title)
        assertEquals("A channel", live.author)
        val soon = PlainAnswer.parse("""{"source":"sabr","reason":"upcoming","detail":"This live event will begin in 2 days.","startsAt":1798455600}""") as PlainAnswer.Sabr
        assertTrue(soon.isUpcoming)
        assertEquals("This live event will begin in 2 days.", soon.detail)
        assertEquals(null, soon.liveUrl)
    }

    @Test
    fun `the lookup and the report post the video with the session bearer`() {
        MockWebServer().use { server ->
            server.start()
            val backend = BackendClient(server.url("/").toString(), sessionToken = "SESSION")
            server.enqueue(MockResponse().setBody(fixture()))
            assertTrue(backend.plainPlayer("aircAruvnKk") is PlainAnswer.Plain)
            val first = server.takeRequest()
            assertEquals("/api/plainPlayer", first.path)
            assertEquals("Bearer SESSION", first.getHeader("Authorization"))
            assertEquals("""{"videoId":"aircAruvnKk"}""", first.body.readUtf8())
            server.enqueue(MockResponse().setBody("""{"ok":true}"""))
            backend.reportPlain("aircAruvnKk", "cutoff")
            val second = server.takeRequest()
            assertEquals("/api/plainPlayer/report", second.path)
            assertEquals("""{"videoId":"aircAruvnKk","kind":"cutoff"}""", second.body.readUtf8())
        }
    }
}
