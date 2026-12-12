package it.micheledg.materialious.network

import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.Json
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RemoteClientTest {
    private lateinit var server: MockWebServer
    private lateinit var client: RemoteClient

    @Before fun setUp() {
        server = MockWebServer().also { it.start() }
        client = RemoteClient(BackendClient(server.url("/").toString(), sessionToken = "tok"))
    }

    @After fun tearDown() = server.shutdown()

    @Test fun listsReceiversWithTheBearerToken() {
        server.enqueue(MockResponse().setBody("""{"receivers":[{"id":"abcdefgh","name":"Living room","own":true,"nowPlaying":{"videoId":"aaaaaaaaaaa","title":"Clip","status":"playing"}},{"id":"zzzzzzzz","name":"Kitchen","own":false,"nowPlaying":null}]}"""))
        val list = client.receivers()
        assertEquals(2, list.size)
        assertEquals("Living room", list[0].name)
        assertEquals("Clip", list[0].nowPlayingTitle)
        assertFalse(list[1].own)
        assertNull(list[1].nowPlayingTitle)
        val request = server.takeRequest()
        assertEquals("/api/user/remote/receivers", request.path)
        assertEquals("Bearer tok", request.getHeader("Authorization"))
    }

    @Test fun pairOutcomes() {
        server.enqueue(MockResponse().setBody("""{"id":"abcdefgh","name":"TV"}"""))
        server.enqueue(MockResponse().setResponseCode(404))
        server.enqueue(MockResponse().setResponseCode(429))
        assertEquals(PairOutcome.Linked("abcdefgh", "TV"), client.pair(" ABCD1234 "))
        assertEquals("ABCD1234", Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["code"]!!.jsonPrimitive.content)
        assertEquals(PairOutcome.NotValid, client.pair("x"))
        assertEquals(PairOutcome.Limited, client.pair("x"))
    }

    @Test fun sendPostsTheCommandAndWhoSentIt() {
        server.enqueue(MockResponse().setResponseCode(202))
        server.enqueue(MockResponse().setResponseCode(404))
        assertTrue(client.send("abcdefgh", RemoteCommand.Seek(42.5), "phone-1"))
        val request = server.takeRequest()
        assertEquals("/api/user/remote/session/abcdefgh/command?from=phone-1", request.path)
        assertEquals("""{"type":"seek","to":42.5}""", request.body.readUtf8())
        assertFalse(client.send("abcdefgh", RemoteCommand.Play, "phone-1"))
    }

    @Test fun commandsMatchTheWireFormat() {
        assertEquals("""{"type":"captions","track":null}""", RemoteCommand.Captions(null).toJson().toString())
        assertEquals("""{"type":"volume","level":1.0}""", RemoteCommand.Volume(3.0).toJson().toString())
        assertEquals("""{"type":"seekBy","delta":-600.0}""", RemoteCommand.SeekBy(-9999.0).toJson().toString())
        assertEquals(
            """{"type":"load","videoId":"aaaaaaaaaaa","startTime":10.0,"queue":[{"videoId":"bbbbbbbbbbb","title":"T"}]}""",
            RemoteCommand.Load("aaaaaaaaaaa", 10.0, listOf(RemoteQueueItem("bbbbbbbbbbb", "T"))).toJson().toString(),
        )
        assertEquals("""{"type":"queueAdd","item":{"videoId":"bbbbbbbbbbb"},"playNext":true}""", RemoteCommand.QueueAdd(RemoteQueueItem("bbbbbbbbbbb"), true).toJson().toString())
    }

    @Test fun followDeliversStatesAndOffline() {
        val body = ": hi\n\n" +
            """data: {"event":"state","sent":1,"state":{"videoId":"aaaaaaaaaaa","title":"Clip","author":"A","status":"playing","position":10,"duration":100,"volume":0.5,"muted":false,"speed":1.5,"live":false,"captions":{"tracks":[{"id":"0","label":"English"}],"active":"0"},"queue":[{"videoId":"bbbbbbbbbbb","title":"Next"}],"index":-1}}""" + "\n\n" +
            """data: {"event":"offline"}""" + "\n\n"
        server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream").setBody(body))
        val events = mutableListOf<RemoteEvent>()
        client.follow("abcdefgh", "Pixel") { events += it }
        assertEquals(2, events.size)
        val state = (events[0] as RemoteEvent.State).state
        assertEquals("Clip", state.title)
        assertEquals("playing", state.status)
        assertEquals(1.5, state.speed, 0.0)
        assertEquals("0", state.activeCaption)
        assertEquals("English", state.captionTracks.single().label)
        assertEquals("Next", state.queue.single().title)
        assertEquals(RemoteEvent.Offline, events[1])
        assertEquals("/api/user/remote/session/abcdefgh?name=Pixel", server.takeRequest().path)
    }

    @Test fun followThrowsWhenTheLinkIsGone() {
        server.enqueue(MockResponse().setResponseCode(404))
        val error = runCatching { client.follow("abcdefgh", "Pixel") {} }.exceptionOrNull() as BackendException
        assertEquals(404, error.code)
    }

    @Test fun positionInterpolatesOnlyWhilePlaying() {
        val playing = RemoteState(status = "playing", position = 10.0, duration = 20.0, speed = 2.0)
        assertEquals(14.0, playing.positionAfter(2000), 0.0001)
        assertEquals(20.0, playing.positionAfter(60_000), 0.0001)
        assertEquals(10.0, playing.copy(status = "paused").positionAfter(5000), 0.0)
    }

    @Test fun sseParserJoinsMultilineData() {
        val got = mutableListOf<String>()
        val parser = SseParser { got += it }
        listOf("data: a", "data: b", "", ": comment", "", "data:c", "").forEach(parser::line)
        assertEquals(listOf("a\nb", "c"), got)
    }
}

class CastMediaTest {
    private lateinit var server: MockWebServer

    @Before fun setUp() { server = MockWebServer().also { it.start() } }
    @After fun tearDown() = server.shutdown()

    private fun media() = CastMedia(BackendClient(server.url("/").toString(), sessionToken = "tok"))

    @Test fun aServedManifestIsCastableThroughTheTicketedRoute() {
        server.enqueue(MockResponse().setBody("""{"ticket":"pay.sig","instance":"https://inv.example"}"""))
        server.enqueue(MockResponse().setBody("<?xml version=\"1.0\"?><MPD></MPD>"))
        val source = media().source("aaaaaaaaaaa", "https://inv.example/")
        val url = (source as CastSource.Playable).manifestUrl
        assertTrue(url.startsWith(server.url("/").toString() + "api/castMedia/manifest/aaaaaaaaaaa/pay.sig?"))
        assertTrue(url.contains("u=https%3A%2F%2Finv.example%2Fapi%2Fmanifest%2Fdash%2Fid%2Faaaaaaaaaaa"))
        assertTrue(url.contains("o=https%3A%2F%2Finv.example"))
        val mint = server.takeRequest()
        assertEquals("Bearer tok", mint.getHeader("Authorization"))
        assertEquals("""{"videoId":"aaaaaaaaaaa","instance":"https://inv.example"}""", mint.body.readUtf8())
        assertNull(server.takeRequest().getHeader("Authorization"))
    }

    @Test fun noConfiguredInstanceMeansNothingIsCastable() {
        server.enqueue(MockResponse().setResponseCode(404))
        assertEquals(CastSource.NotConfigured, media().source("aaaaaaaaaaa", "https://inv.example"))
    }

    @Test fun aManifestTheInstanceCannotServeIsNotCastable() {
        server.enqueue(MockResponse().setBody("""{"ticket":"pay.sig"}"""))
        server.enqueue(MockResponse().setResponseCode(502))
        assertEquals(CastSource.NotCastable, media().source("aaaaaaaaaaa", "https://inv.example"))
        server.enqueue(MockResponse().setBody("""{"ticket":"pay.sig"}"""))
        server.enqueue(MockResponse().setBody("not a manifest"))
        assertEquals(CastSource.NotCastable, media().source("aaaaaaaaaaa", "https://inv.example"))
    }
}
