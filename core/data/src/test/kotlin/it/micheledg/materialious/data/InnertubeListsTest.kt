package it.micheledg.materialious.data

import it.micheledg.materialious.network.Fetcher
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The lists read from YouTube's own answers, recorded on 2026-12-21 and trimmed to a few items. */
class InnertubeListsTest {
    private fun answer(name: String): JsonObject = Fixtures.element(name).jsonObject

    @Test fun `the related list is the secondary results with their lengths, channels and ages`() {
        val list = InnertubeParse.related(answer("innertube-next.json"))
        assertEquals(listOf("C6Vwl8bD33s", "H9gYtg2dQnQ", "ZnH9WjE7x8c", "E8gmARGvPlI"), list.map { it.videoId })
        val first = list.first()
        assertEquals("Rick Astley - Together Forever (1 Hour)", first.title)
        assertEquals("Jacob Neill", first.author)
        assertEquals("UC-ZK_AD388lNwLicR6j4umw", first.authorId)
        assertEquals(3695, first.lengthSeconds)
        assertEquals("444K", first.viewCountText)
        assertEquals("11y ago", first.publishedText)
        assertEquals(279, list.last().lengthSeconds)
        assertEquals("1.1B", list.last().viewCountText)
        // A stream that has ended is a video, not a live one.
        assertFalse(list[1].liveNow)
        assertEquals("Streamed 5h ago", list[1].publishedText)
    }

    @Test fun `a card carries the stills the app loads through its instance`() {
        val first = InnertubeParse.related(answer("innertube-next.json")).first()
        assertEquals("/vi/C6Vwl8bD33s/maxres.jpg", Thumbs.best(first.videoThumbnails, "https://yt.example")?.removePrefix("https://yt.example"))
        assertTrue(first.authorThumbnails.isNotEmpty())
    }

    @Test fun `a search answer is its video results`() {
        val list = InnertubeParse.search(answer("innertube-search.json"))
        assertEquals(4, list.size)
        val first = list.first()
        assertEquals("vEg5tEG0kSw", first.videoId)
        assertEquals("EVERY Grand Prix Highlight Of The 2026 F1 Season", first.title)
        assertEquals("FORMULA 1", first.author)
        assertEquals("UCB_qr75-ydFVKSF9Dmo6izg", first.authorId)
        assertEquals(11084, first.lengthSeconds)
        assertEquals("942K", first.viewCountText)
        assertEquals("7 days ago", first.publishedText)
    }

    @Test fun `a channel's videos take the channel's name and id`() {
        val list = InnertubeParse.channel(answer("innertube-channel-videos.json"), "UCuAXFkgsw1L7xaCfnd5JJOw", short = false)
        assertEquals(listOf("4uPCwfHYAlk", "PXC_PYeB6F8", "LaOUkDBDjW8", "wvr7-pDJUOA"), list.map { it.videoId })
        assertTrue(list.all { it.authorId == "UCuAXFkgsw1L7xaCfnd5JJOw" && it.author == "Rick Astley" })
        assertEquals(277, list.first().lengthSeconds)
        assertEquals("28K", list.first().viewCountText)
        assertEquals("3 weeks ago", list.first().publishedText)
    }

    @Test fun `a channel's Shorts are Shorts without a length`() {
        val list = InnertubeParse.channel(answer("innertube-channel-shorts.json"), "UCB_qr75-ydFVKSF9Dmo6izg", short = true)
        assertEquals(listOf("gdE9a74zB54", "Z31BHwUlnVg", "js5JJsDLb-U", "BsLbTRojpmo"), list.map { it.videoId })
        assertTrue(list.all { it.isShort && it.lengthSeconds == 0 })
        assertEquals("97K", list.first().viewCountText)
        assertEquals("UCB_qr75-ydFVKSF9Dmo6izg", list.first().authorId)
    }

    @Test fun `an answer without lists is an empty list`() {
        assertTrue(InnertubeParse.related(JsonObject(emptyMap())).isEmpty())
        assertTrue(InnertubeParse.search(JsonObject(emptyMap())).isEmpty())
    }

    @Test fun `clock text is read as seconds`() {
        assertEquals(3695, InnertubeParse.seconds("1:01:35"))
        assertEquals(279, InnertubeParse.seconds("4:39"))
        assertEquals(null, InnertubeParse.seconds("LIVE"))
        assertEquals(null, InnertubeParse.seconds("12"))
        assertEquals(null, InnertubeParse.seconds(null))
    }

    @Test fun `a request is a post to youtubei with the session's context and the asked fields`() {
        val seen = ArrayList<Pair<String, String>>()
        val fetcher = object : Fetcher {
            override fun open(url: String, headers: Map<String, String>, body: ByteArray?, method: String?): Response {
                seen += url to (body?.toString(Charsets.UTF_8) ?: "")
                val text = when {
                    url.contains("sw.js_data") -> SW_DATA
                    else -> Fixtures.text("innertube-next.json")
                }
                return Response.Builder().request(Request.Builder().url(url).build()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body(text.toResponseBody("application/json".toMediaType())).build()
            }
        }
        val list = InnertubeLists(fetcher).related("dQw4w9WgXcQ")
        assertEquals(4, list.size)
        val (url, body) = seen.last()
        assertTrue(url, url.startsWith("https://www.youtube.com/youtubei/v1/next?"))
        assertTrue(body, body.contains("\"videoId\":\"dQw4w9WgXcQ\"") && body.contains("\"clientName\":\"WEB\""))
    }

    private companion object {
        /** `/sw.js_data` with only the cells a session reads: visitor data at 13, client version at 16. */
        val SW_DATA: String = run {
            val device = MutableList<Any?>(120) { null }
            device[0] = "en"; device[13] = "VISITOR"; device[16] = "2.20261210.01.00"; device[79] = "Europe/Rome"
            fun json(v: Any?): String = when (v) { null -> "null"; is String -> "\"$v\""; is List<*> -> v.joinToString(",", "[", "]") { json(it) }; else -> "$v" }
            ")]}'\n" + json(listOf(listOf(null, null, listOf(listOf(device)))))
        }
    }
}
