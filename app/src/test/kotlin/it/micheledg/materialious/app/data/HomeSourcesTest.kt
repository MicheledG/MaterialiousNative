package it.micheledg.materialious.app.data

import it.micheledg.materialious.data.FakeInvidiousApi
import it.micheledg.materialious.data.Fixtures
import it.micheledg.materialious.data.InnertubeLists
import it.micheledg.materialious.network.Fetcher
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class HomeSourcesTest {
    private val log = ArrayList<String>()
    private var oldSink: (String) -> Unit = {}

    @Before fun capture() { oldSink = HomeLog.sink; HomeLog.sink = { log += it } }
    @After fun restore() { HomeLog.sink = oldSink }

    private fun answer(url: String, code: Int, text: String) =
        Response.Builder().request(Request.Builder().url(url).build()).protocol(Protocol.HTTP_1_1).code(code).message("x")
            .body(text.toResponseBody("application/json".toMediaType())).build()

    /** YouTube answering [body] to every call after the session, or [code] with nothing. */
    private fun youtube(code: Int = 200, body: String = Fixtures.text("innertube-next.json")) = object : Fetcher {
        override fun open(url: String, headers: Map<String, String>, body: ByteArray?, method: String?): Response = when {
            url.contains("sw.js_data") -> answer(url, 200, SW)
            url.contains("/config") -> answer(url, 500, "")
            else -> answer(url, code, if (code == 200) body0(url) else "")
        }
        private fun body0(@Suppress("UNUSED_PARAMETER") url: String) = body
    }

    private fun sources(fetcher: Fetcher, invidious: FakeInvidiousApi = FakeInvidiousApi()) =
        HomeSources(InnertubeLists(fetcher), invidious, kotlinx.coroutines.Dispatchers.Unconfined)

    @Test fun `the related list is YouTube's, Invidious is not asked`() = runTest {
        val invidious = FakeInvidiousApi()
        val list = sources(youtube(), invidious).related("dQw4w9WgXcQ")
        assertEquals(listOf("C6Vwl8bD33s", "H9gYtg2dQnQ", "ZnH9WjE7x8c", "E8gmARGvPlI"), list.map { it.videoId })
        assertTrue(invidious.calls.isEmpty())
    }

    @Test fun `a related list that fails is never asked of the instance, which would resolve the video's streams`() = runTest {
        val invidious = FakeInvidiousApi()
        assertTrue(runCatching { sources(youtube(code = 429), invidious).related("dQw4w9WgXcQ") }.isFailure)
        assertTrue(sources(youtube(body = "{}"), invidious).related("dQw4w9WgXcQ").isEmpty())
        assertTrue(invidious.calls.toString(), invidious.calls.isEmpty())
    }

    @Test fun `when YouTube fails the instance answers, and the log says so`() = runTest {
        val invidious = FakeInvidiousApi()
        val list = sources(youtube(code = 429), invidious).channelShorts("UCx")
        assertEquals(Fixtures.channelShorts.map { it.videoId }, list.map { it.videoId })
        assertTrue(log.toString(), log.any { it.startsWith("youtube shorts failed: YouTubeException") })
    }

    @Test fun `when YouTube answers nothing the instance is asked too`() = runTest {
        val invidious = FakeInvidiousApi()
        val list = sources(youtube(body = "{}"), invidious).channelShorts("UCx")
        assertEquals(Fixtures.channelShorts.map { it.videoId }, list.map { it.videoId })
        assertTrue(log.toString(), log.any { it.startsWith("youtube shorts answered nothing") })
    }

    @Test fun `Home asks again after ten minutes away, once`() {
        val away = HomeAway()
        assertEquals(false, away.stale(1_000))
        away.left(1_000)
        assertEquals(false, away.stale(1_000 + 9 * 60_000))
        away.left(1_000)
        assertEquals(true, away.stale(1_000 + 10 * 60_000))
        assertEquals(false, away.stale(1_000 + 20 * 60_000))
    }

    private companion object {
        val SW: String = run {
            val device = MutableList<Any?>(120) { null }
            device[0] = "en"; device[13] = "VISITOR"; device[16] = "2.20261210.01.00"; device[79] = "Europe/Rome"
            fun json(v: Any?): String = when (v) { null -> "null"; is String -> "\"$v\""; is List<*> -> v.joinToString(",", "[", "]") { json(it) }; else -> "$v" }
            ")]}'\n" + json(listOf(listOf(null, null, listOf(listOf(device)))))
        }
    }
}
