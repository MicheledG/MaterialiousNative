package it.micheledg.materialious.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Base64

/** A reversible stand-in for libsodium (the real cipher lives in the app and is proven by its golden vectors). */
class ReversingCipher : FieldCipher {
    private fun b64(s: String) = Base64.getUrlEncoder().withoutPadding().encodeToString(s.toByteArray())
    override fun seal(text: String) = Sealed("c:" + b64(text), "n")
    override fun open(cipher: String, nonce: String): String? =
        if (cipher.startsWith("c:") && nonce == "n") String(Base64.getUrlDecoder().decode(cipher.removePrefix("c:"))) else null
    override fun rowKey(value: String) = "h-$value"
}

class AccountApiTest {
    private lateinit var server: MockWebServer
    private val cipher = ReversingCipher()

    @Before fun start() { server = MockWebServer().also { it.start() } }
    @After fun stop() { server.shutdown() }

    private fun api() = HttpAccountApi(server.url("/").toString(), "tok", cipher)
    private fun sealed(name: String, v: String) = "\"${name}Cipher\":\"${cipher.seal(v).cipher}\",\"${name}Nonce\":\"n\""

    @Test fun historyDecryptsEveryFieldAndSendsThePageAndBearer() = runTest {
        server.enqueue(MockResponse().setBody("[{\"id\":\"h-v1\",\"watched\":\"2026-12-01T10:00:00.000Z\",\"progress\":42,\"lengthSeconds\":300,${sealed("videoId", "v1")},${sealed("title", "A title")},${sealed("author", "Chan")},${sealed("authorId", "UC1")},${sealed("thumbnail", "https://t/1.jpg")}}]"))
        val entries = api().history(0)
        val r = server.takeRequest()
        assertEquals("/api/user/history?page=0", r.path)
        assertEquals("Bearer tok", r.getHeader("Authorization"))
        assertEquals(1, entries.size)
        val e = entries.single()
        assertEquals("v1", e.videoId); assertEquals("A title", e.title); assertEquals("UC1", e.authorId); assertEquals(42, e.progress)
        assertEquals(java.time.Instant.parse("2026-12-01T10:00:00Z").toEpochMilli(), e.watched)
    }

    @Test fun sealedRowsAreOpenedOffTheCallersThread() = runTest {
        val caller = Thread.currentThread()
        var openedOn: Thread? = null
        val spy = object : FieldCipher by cipher {
            override fun open(cipher: String, nonce: String): String? {
                openedOn = Thread.currentThread()
                return this@AccountApiTest.cipher.open(cipher, nonce)
            }
        }
        server.enqueue(MockResponse().setBody("[{${sealed("videoId", "v1")}}]"))
        HttpAccountApi(server.url("/").toString(), "tok", spy).history(0)
        assertTrue(openedOn != null && openedOn != caller)
    }

    @Test fun historyRowThatDoesNotDecryptIsSkipped() = runTest {
        server.enqueue(MockResponse().setBody("[{\"id\":\"x\",\"videoIdCipher\":\"bad\",\"videoIdNonce\":\"n\"}]"))
        assertTrue(api().history(0).isEmpty())
    }

    @Test fun savingHistoryNestsCipherAndNonceLikeTheWebClient() = runTest {
        server.enqueue(MockResponse())
        api().saveHistory(VideoRef("v1", "T", "A", "UC1", "https://t", 99), 5)
        val r = server.takeRequest()
        assertEquals("POST", r.method); assertEquals("/api/user/history", r.path)
        val o = kotlinx.serialization.json.Json.parseToJsonElement(r.body.readUtf8()).jsonObject
        assertEquals("h-v1", o["id"]!!.jsonPrimitive.content)
        assertEquals(5, o["progress"]!!.jsonPrimitive.content.toInt())
        assertEquals(99, o["lengthSeconds"]!!.jsonPrimitive.content.toInt())
        val title = o["title"] as JsonObject
        assertEquals("n", title["nonce"]!!.jsonPrimitive.content)
        assertEquals("T", cipher.open(title["cipher"]!!.jsonPrimitive.content, "n"))
    }

    @Test fun historyRowKeysAreUsedForSingleDeletes() = runTest {
        server.enqueue(MockResponse()); api().deleteHistoryItem("v1")
        val r = server.takeRequest(); assertEquals("DELETE", r.method); assertEquals("/api/user/history/h-v1", r.path)
        server.enqueue(MockResponse()); api().clearHistory()
        assertEquals("/api/user/history", server.takeRequest().path)
    }

    @Test fun playlistsDecryptAndKeepTheEntryIds() = runTest {
        server.enqueue(MockResponse().setBody("[{\"id\":\"abc\",\"owner\":{\"username\":\"michele\"},${sealed("title", "Watch later")},\"updatedAt\":\"2026-12-02T00:00:00.000Z\",\"videos\":[{\"id\":\"e1\",\"lengthSeconds\":60,\"viewCount\":\"7\",${sealed("videoId", "v1")},${sealed("title", "T1")},${sealed("author", "A")},${sealed("authorId", "UC")},${sealed("thumbnail", "https://t/1")}}]}]"))
        val list = api().playlists().single()
        assertEquals("materialious-abc", list.playlistId)
        assertEquals("Watch later", list.title)
        assertTrue(list.isBackend)
        assertEquals("e1", list.videos.single().indexId)
        assertEquals(7L, list.videos.single().viewCount)
        assertEquals(1, list.videoCount)
    }

    @Test fun playlistPageCutsTheWholeListInto100() = runTest {
        val vids = (1..150).joinToString(",") { "{\"id\":\"e$it\",\"lengthSeconds\":1,\"viewCount\":0,${sealed("videoId", "v$it")},${sealed("title", "t")},${sealed("author", "a")},${sealed("authorId", "u")},${sealed("thumbnail", "x")}}" }
        val body = "{\"id\":\"abc\",\"owner\":{\"username\":\"m\"},${sealed("title", "Long")},\"updatedAt\":\"2026-12-02T00:00:00.000Z\",\"videos\":[$vids]}"
        server.enqueue(MockResponse().setBody(body)); server.enqueue(MockResponse().setBody(body))
        assertEquals(100, api().playlist("materialious-abc", 1).videos.size)
        val second = api().playlist("materialious-abc", 2).videos
        assertEquals(50, second.size)
        assertEquals("v101", second.first().videoId)
    }

    @Test fun addingToABackendPlaylistSealsEveryField() = runTest {
        server.enqueue(MockResponse())
        api().addToPlaylist("materialious-abc", VideoRef("v1", "T", "A", "UC", "https://t", 10, 5))
        val r = server.takeRequest()
        assertEquals("/api/user/playlists/abc/videos", r.path)
        val o = kotlinx.serialization.json.Json.parseToJsonElement(r.body.readUtf8()).jsonObject
        assertEquals("v1", cipher.open(o["videoIdCipher"]!!.jsonPrimitive.content, o["videoIdNonce"]!!.jsonPrimitive.content))
        assertEquals("10", o["lengthSeconds"]!!.jsonPrimitive.content)
        assertEquals("5", o["viewCount"]!!.jsonPrimitive.content)
    }

    @Test fun aForeignPlaylistIdIsRefused() = runTest {
        try { api().deletePlaylist("PLinvidious"); org.junit.Assert.fail() } catch (_: IllegalArgumentException) {}
        assertEquals(0, server.requestCount)
    }

    @Test fun subscriptionsUseHashedRowKeys() = runTest {
        server.enqueue(MockResponse().setBody("{\"amSubscribed\":true}"))
        assertTrue(api().isSubscribed("UC1"))
        assertEquals("/api/user/subscriptions/h-UC1", server.takeRequest().path)
        server.enqueue(MockResponse().setBody("{\"amSubscribed\":false}"))
        assertFalse(api().isSubscribed("UC1"))
        server.takeRequest()
        server.enqueue(MockResponse().setResponseCode(500))
        try { api().isSubscribed("UC1"); org.junit.Assert.fail() } catch (e: it.micheledg.materialious.network.BackendException) { assertEquals(500, e.code) }
        server.takeRequest()
        server.enqueue(MockResponse())
        api().subscribe("UC1", "Chan")
        val r = server.takeRequest()
        assertEquals("POST", r.method)
        val o = kotlinx.serialization.json.Json.parseToJsonElement(r.body.readUtf8()).jsonObject
        assertEquals("Chan", cipher.open(o["channelNameCipher"]!!.jsonPrimitive.content, "n"))
        assertNull(o["channelId"])
    }

    @Test fun subscriptionListDecrypts() = runTest {
        server.enqueue(MockResponse().setBody("{\"subscriptions\":[{${sealed("channelId", "UC1")},${sealed("channelName", "Chan")},\"lastRSSFetch\":\"2026-12-01T00:00:00Z\"}]}"))
        assertEquals(listOf(Subscription("Chan", "UC1")), api().subscriptions())
    }
}
