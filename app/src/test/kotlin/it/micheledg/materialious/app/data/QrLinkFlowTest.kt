package it.micheledg.materialious.app.data

import it.micheledg.materialious.network.AccountClient
import it.micheledg.materialious.network.BackendClient
import it.micheledg.materialious.network.LinkKind
import it.micheledg.materialious.network.LinkTarget
import it.micheledg.materialious.network.RemoteClient
import it.micheledg.materialious.network.Sodium
import it.micheledg.materialious.network.SodiumBase64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class QrLinkFlowTest {
    private val server = MockWebServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val screen = Sodium.boxKeyPair()
    private val paths = java.util.concurrent.CopyOnWriteArrayList<String>()
    private var status = """{"status":"awaiting","receiverPublicKey":"${SodiumBase64.encode(screen.publicKey)}"}"""
    private var statusCode = 200
    private var pairCode = 200

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                paths += request.method + " " + request.path
                return when {
                    request.path == "/api/user/quickConnect/K7M2Q9XA" -> MockResponse().setResponseCode(statusCode).setBody(status)
                    request.path == "/api/user/session" -> MockResponse().setBody("""{"token":"new-session"}""")
                    request.path == "/api/user/me" -> MockResponse().setBody("""{"username":"alice"}""")
                    request.path == "/api/user/quickConnect/K7M2Q9XA/credentials" -> MockResponse().setBody("{}")
                    request.path == "/api/user/remote/pair" -> MockResponse().setResponseCode(pairCode).setBody("""{"id":"abcdefgh","name":"Living room"}""")
                    request.path == "/api/user/remote/receivers" -> MockResponse().setBody("""{"receivers":[{"id":"abcdefgh","name":"Living room","own":false,"nowPlaying":null}]}""")
                    request.path!!.startsWith("/api/user/remote/session/abcdefgh") -> MockResponse().setHeader("Content-Type", "text/event-stream").setBody("")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
    }

    @After fun stop() { scope.cancel(); server.shutdown() }

    private fun flow(): QrLinkFlow {
        val url = server.url("/").toString()
        val remote = RemoteController(RemoteClient(BackendClient(url, "tok")), scope, backoffMs = listOf(50))
        return QrLinkFlow(AccountClient(url, "tok"), "MASTER", remote)
    }

    private val signIn = LinkTarget(LinkKind.SignIn, "K7M2Q9XA")
    private val remoteLink = LinkTarget(LinkKind.Remote, "K7M2Q9XA")

    @Test fun `a code a screen waits on is confirmed, and an expired or taken one is not asked about`() = runBlocking {
        assertEquals(LinkCheck.Confirm, flow().check(signIn))
        statusCode = 404
        assertEquals(LinkCheck.Expired, flow().check(signIn))
        statusCode = 200
        status = """{"status":"completed","receiverPublicKey":"x"}"""
        assertEquals(LinkCheck.Expired, flow().check(signIn))
    }

    @Test fun `a code of a signed-in device is not offered a sign-in from this signed-in one`() = runBlocking {
        status = """{"status":"pending","receiverPublicKey":null}"""
        assertEquals(LinkCheck.AlreadySignedIn, flow().check(signIn))
    }

    @Test fun `a phone link code is asked about nothing before the person says yes`() = runBlocking {
        assertEquals(LinkCheck.Confirm, flow().check(remoteLink))
        assertTrue(paths.isEmpty())
    }

    @Test fun `confirming sends a new session, not this one, and says so`() = runBlocking {
        assertEquals(LinkResult.Done, flow().confirm(signIn))
        assertTrue("POST /api/user/session" in paths)
        assertTrue("POST /api/user/quickConnect/K7M2Q9XA/credentials" in paths)
    }

    @Test fun `a code that ran out while the dialog was open is reported as expired and sends nothing`() = runBlocking {
        statusCode = 404
        assertEquals(LinkResult.Expired, flow().confirm(signIn))
        assertFalse(paths.any { it.contains("credentials") || it.endsWith("/api/user/session") })
    }

    @Test fun `confirming a phone link pairs with the TV and selects it`() = runBlocking {
        val f = flow()
        assertEquals(LinkResult.Done, f.confirm(remoteLink))
        assertTrue("POST /api/user/remote/pair" in paths)
    }

    @Test fun `a refused or limited pairing says which`() = runBlocking {
        pairCode = 404
        assertEquals(LinkResult.NotValid, flow().confirm(remoteLink))
        pairCode = 429
        assertEquals(LinkResult.Limited, flow().confirm(remoteLink))
    }

    @Test fun `no server answer is a failure to send, never a crash`() = runBlocking {
        server.shutdown()
        assertEquals(LinkResult.SendFailed, flow().confirm(signIn))
        assertEquals(LinkCheck.Failed, flow().check(signIn))
        assertEquals(LinkResult.Network, flow().confirm(remoteLink))
    }
}
