package it.micheledg.materialious.network

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountTest {
    private val server = MockWebServer()

    @After
    fun stop() = server.shutdown()

    private fun url() = server.url("/").toString().trimEnd('/')

    @Test
    fun `settings map from decrypted keyValue text and unset keys keep defaults`() {
        val s = SyncedSettings.fromRaw(
            mapOf(
                "authToken" to """{"username":"michele","token":"SID=abc","instance":"https://yt.example.org"}""",
                "invidiousInstance" to "https://other.example.org/",
                "darkMode" to "true",
                "hideShorts" to "true",
                "region" to null,
            ),
        )
        assertEquals(InvidiousLink("michele", "SID=abc", "https://yt.example.org"), s.invidiousLink)
        assertEquals("https://yt.example.org", s.feedInstance)
        assertEquals(true, s.darkMode)
        assertTrue(s.hideShorts)
        assertNull(s.region)
        assertTrue(s.displayThumbnailAvatars)
    }

    @Test
    fun `feed instance falls back to the configured instance and a broken link is ignored`() {
        val s = SyncedSettings.fromRaw(mapOf("authToken" to "not json", "invidiousInstance" to "https://i.example.org/"))
        assertNull(s.invidiousLink)
        assertEquals("https://i.example.org", s.feedInstance)
        assertNull(SyncedSettings.fromRaw(emptyMap()).darkMode)
    }

    @Test
    fun `config is read from the first-run probe`() {
        val c = ServerConfig.parse("""{"backend":"materialious","version":"1.2","internalAuth":true,"quickConnect":true,"requireAuth":true,"captchaDisabled":false}""")
        assertTrue(c.isMaterialious && c.internalAuth && c.quickConnect && c.requireAuth)
        assertFalse(c.registrationAllowed)
    }

    @Test
    fun `quick connect pairing posts the public key and opens what a signed-in device sends`() {
        server.enqueue(MockResponse().setBody("""{"code":"ABCD1234","expires":"2026-12-10T10:05:00.000Z"}"""))
        val client = AccountClient(url())
        val pairing = client.startQuickConnect()
        assertEquals("ABCD1234", pairing.code)
        val posted = server.takeRequest()
        assertEquals("/api/user/quickConnect/pair", posted.path)
        assertTrue(posted.getHeader("Authorization") == null)
        assertTrue(posted.body.readUtf8().contains(SodiumBase64.encode(pairing.keyPair.publicKey)))

        server.enqueue(MockResponse().setResponseCode(404))
        assertNull(client.pollQuickConnect(pairing))

        val payload = """{"token":"tok","masterKey":"mk","username":"alice"}"""
        val cipher = SodiumBase64.encode(Sodium.sealBox(payload.toByteArray(), pairing.keyPair.publicKey))
        server.enqueue(MockResponse().setBody("""{"cipher":"$cipher"}"""))
        val creds = client.pollQuickConnect(pairing)
        assertEquals(QuickConnectCredentials("tok", "mk", "alice"), creds)
    }

    @Test
    fun `a cipher for another key is not accepted`() {
        server.enqueue(MockResponse().setBody("""{"code":"ABCD1234","expires":"2026-12-10T10:05:00.000Z"}"""))
        val client = AccountClient(url())
        val pairing = client.startQuickConnect()
        val other = Sodium.boxKeyPair()
        server.takeRequest()
        server.enqueue(MockResponse().setBody("""{"cipher":"${SodiumBase64.encode(Sodium.sealBox("{}".toByteArray(), other.publicKey))}"}"""))
        assertNull(client.pollQuickConnect(pairing))
    }

    @Test
    fun `keyValue treats 404 as unset and sends the bearer`() {
        server.enqueue(MockResponse().setResponseCode(404))
        server.enqueue(MockResponse().setBody("""{"valueCipher":"c","valueNonce":"n"}"""))
        val client = AccountClient(url(), "session-token")
        assertNull(client.keyValue("darkMode"))
        assertNotNull(client.keyValue("darkMode"))
        assertEquals("Bearer session-token", server.takeRequest().getHeader("Authorization"))
    }

    @Test
    fun `feed with a SID sends only the SID, never the Materialious bearer`() {
        server.enqueue(
            MockResponse().setBody(
                """{"notifications":[],"videos":[{"type":"video","videoId":"v1","title":"T","author":"A","authorId":"UC1","lengthSeconds":65,"viewCount":1200,"published":1700000000,"publishedText":"2 days ago","unknownField":1,"videoThumbnails":[{"quality":"medium","url":"/vi/v1/mqdefault.jpg","width":320,"height":180}]}]}""",
            ),
        )
        val link = InvidiousLink("u", "SID=zzz", null)
        val c = InvidiousClient(url(), url(), "bearer", link)
        val videos = c.feed(2)
        assertEquals("v1", videos.single().videoId)
        assertEquals(1200L, videos.single().viewCount)
        val req = server.takeRequest()
        assertEquals("SID=zzz", req.getHeader("X-Invidious-SID"))
        assertNull(req.getHeader("Authorization"))
        assertTrue(req.path!!.contains("page=2"))

        server.enqueue(MockResponse().setBody("""{"videos":[]}"""))
        InvidiousClient(url(), "https://backend.example.org", "bearer", InvidiousLink("u", "tok", null)).feed(1)
        assertEquals("Bearer tok", server.takeRequest().getHeader("Authorization"))
    }

    @Test
    fun `feed merges notifications and videos without duplicates`() {
        val v = { id: String -> """{"videoId":"$id","title":"T","author":"A","authorId":"U"}""" }
        server.enqueue(MockResponse().setBody("""{"notifications":[${v("a")},${v("b")}],"videos":[${v("b")},${v("c")}]}"""))
        val link = InvidiousLink("u", "SID=abc", null)
        val ids = InvidiousClient(url(), "https://backend.example.org", null, link).feed(1).map { it.videoId }
        assertEquals(listOf("a", "b", "c"), ids)
    }
}
