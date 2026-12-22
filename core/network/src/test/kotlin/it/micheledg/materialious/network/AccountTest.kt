package it.micheledg.materialious.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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
                "authToken" to """{"username":"alice","token":"SID=abc","instance":"https://yt.example.org"}""",
                "invidiousInstance" to "https://other.example.org/",
                "darkMode" to "true",
                "hideShorts" to "true",
                "region" to null,
            ),
        )
        assertEquals(InvidiousLink("alice", "SID=abc", "https://yt.example.org"), s.invidiousLink)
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
    fun `several rows are written in one request, and an older server says it has no such route`() {
        server.enqueue(MockResponse())
        server.enqueue(MockResponse().setResponseCode(405))
        server.enqueue(MockResponse().setResponseCode(404))
        server.enqueue(MockResponse().setResponseCode(500))
        val client = AccountClient(url(), "session-token")
        val rows = mapOf("feedProfile.0" to EncryptedValue("c", "n"))
        assertTrue(client.replaceKeyValues(rows, listOf("feedProfile.1")))
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/user/keyValue", request.path)
        assertEquals("""{"rows":[{"key":"feedProfile.0","valueCipher":"c","valueNonce":"n"}],"remove":["feedProfile.1"]}""", request.body.readUtf8())
        assertFalse(client.replaceKeyValues(rows, emptyList()))
        assertFalse(client.replaceKeyValues(rows, emptyList()))
        assertTrue(runCatching { client.replaceKeyValues(rows, emptyList()) }.exceptionOrNull() is BackendException)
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

    @Test
    fun `signing out the other devices sends a bearer DELETE and reads the count`() {
        server.enqueue(MockResponse().setBody("""{"sessions":3,"streams":1}"""))
        assertEquals(3, AccountClient(url(), "session-token").revokeOtherSessions())
        val r = server.takeRequest()
        assertEquals("DELETE", r.method)
        assertEquals("/api/user/session/others", r.path)
        assertEquals("Bearer session-token", r.getHeader("Authorization"))
    }

    @Test
    fun `signing out the other devices fails on a refusal and says which`() {
        server.enqueue(MockResponse().setResponseCode(401))
        val e = runCatching { AccountClient(url(), "old").revokeOtherSessions() }.exceptionOrNull() as BackendException
        assertEquals(401, e.code)
    }

    @Test
    fun `a sign-in is sent as a new session sealed to the key the screen registered`() {
        val screen = Sodium.boxKeyPair()
        server.enqueue(MockResponse().setBody("""{"status":"awaiting","receiverPublicKey":"${SodiumBase64.encode(screen.publicKey)}"}"""))
        server.enqueue(MockResponse().setBody("""{"token":"fresh-session"}"""))
        server.enqueue(MockResponse().setBody("""{"username":"alice"}"""))
        server.enqueue(MockResponse().setBody("""{"success":true}"""))
        val sent = AccountClient(url(), "my-session").sendQuickConnect("k7m2-q9xa", "MASTERKEY")
        assertEquals(QuickConnectSend.Sent, sent)
        assertEquals("/api/user/quickConnect/K7M2Q9XA", server.takeRequest().path)
        val session = server.takeRequest()
        assertEquals("POST", session.method)
        assertEquals("/api/user/session", session.path)
        assertEquals("Bearer my-session", session.getHeader("Authorization"))
        assertEquals("/api/user/me", server.takeRequest().path)
        val post = server.takeRequest()
        assertEquals("/api/user/quickConnect/K7M2Q9XA/credentials", post.path)
        val cipher = Json.parseToJsonElement(post.body.readUtf8()).jsonObject.getValue("cipher").jsonPrimitive.content
        val opened = Sodium.sealOpen(SodiumBase64.decode(cipher), screen.publicKey, screen.privateKey)!!
        val credentials = Json.decodeFromString(QuickConnectCredentials.serializer(), opened.toString(Charsets.UTF_8))
        // Its own session, never a copy of the sender's.
        assertEquals(QuickConnectCredentials("fresh-session", "MASTERKEY", "alice"), credentials)
    }

    @Test
    fun `a code nobody waits on is not sent a sign-in and no session is made`() {
        server.enqueue(MockResponse().setBody("""{"status":"pending","receiverPublicKey":null}"""))
        assertEquals(QuickConnectSend.Unknown, AccountClient(url(), "t").sendQuickConnect("K7M2Q9XA", "KEY"))
        server.enqueue(MockResponse().setResponseCode(404))
        assertEquals(QuickConnectSend.Unknown, AccountClient(url(), "t").sendQuickConnect("K7M2Q9XA", "KEY"))
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `a receiver registration reports taken, gone and the proof of work`() {
        val c = AccountClient(url())
        server.enqueue(MockResponse().setBody("""{"success":true}"""))
        val ok = c.registerQuickConnectReceiver("K7M2Q9XA", 1_000, captchaDisabled = true) as ReceiverRegistration.Registered
        assertEquals("K7M2Q9XA", ok.pairing.code)
        val body = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        assertEquals(SodiumBase64.encode(ok.pairing.keyPair.publicKey), body.getValue("publicKey").jsonPrimitive.content)
        server.enqueue(MockResponse().setResponseCode(409))
        assertEquals(ReceiverRegistration.Taken, c.registerQuickConnectReceiver("K7M2Q9XA", 1_000, true))
        server.enqueue(MockResponse().setResponseCode(404))
        assertEquals(ReceiverRegistration.NotFound, c.registerQuickConnectReceiver("K7M2Q9XA", 1_000, true))
        server.enqueue(MockResponse().setResponseCode(400))
        assertEquals(ReceiverRegistration.CaptchaRefused, c.registerQuickConnectReceiver("K7M2Q9XA", 1_000, true))
    }
}
