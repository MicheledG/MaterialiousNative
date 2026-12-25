package it.micheledg.materialious.app.data

import it.micheledg.materialious.network.BackendClient
import it.micheledg.materialious.network.RemoteClient
import it.micheledg.materialious.network.RemoteCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.delay
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class RemoteControllerTest {
    private lateinit var server: MockWebServer
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val commands = java.util.concurrent.CopyOnWriteArrayList<String>()

    @Before fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.path == "/api/user/remote/receivers" -> MockResponse().setBody("""{"receivers":[{"id":"abcdefgh","name":"Living room","own":true,"nowPlaying":null}]}""")
                request.path!!.startsWith("/api/user/remote/session/abcdefgh/command") -> { commands += request.body.readUtf8(); MockResponse().setResponseCode(202) }
                request.path!!.substringBefore("?") == "/api/user/remote/session/abcdefgh" -> MockResponse().setHeader("Content-Type", "text/event-stream")
                    .setBody("""data: {"event":"state","sent":1,"state":{"videoId":"aaaaaaaaaaa","title":"Clip","author":"A","status":"paused","position":5,"duration":50,"volume":1,"muted":false,"speed":1,"live":false,"captions":{"tracks":[],"active":null},"queue":[],"index":-1}}""" + "\n\n")
                else -> MockResponse().setResponseCode(404)
            }
        }
        server.start()
    }

    @After fun tearDown() { scope.cancel(); server.shutdown() }

    private fun controller() = RemoteController(RemoteClient(BackendClient(server.url("/").toString(), "tok")), scope, backoffMs = listOf(50))

    private suspend fun until(check: () -> Boolean) = withTimeout(5_000) { while (!check()) delay(20) }

    @Test fun selectsATvFollowsItsStateAndSendsCommands() = runBlocking {
        val remote = controller()
        remote.refresh()
        until { remote.ui.value.receivers.isNotEmpty() }
        remote.select(remote.ui.value.receivers.single())
        until { remote.ui.value.state.videoId == "aaaaaaaaaaa" }
        assertEquals("Clip", remote.ui.value.state.title)
        remote.send(RemoteCommand.Play)
        until { commands.isNotEmpty() }
        assertEquals("""{"type":"play"}""", commands.single())
        remote.disconnect()
        assertNull(remote.ui.value.selected)
    }

    @Test fun aCommandTheServerDoesNotTakeIsSaidAndTheNextOneClearsIt() = runBlocking {
        val remote = controller()
        remote.refresh()
        until { remote.ui.value.receivers.isNotEmpty() }
        remote.select(remote.ui.value.receivers.single())
        val working = server.dispatcher
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setResponseCode(429)
        }
        var taken = 0
        remote.send(RemoteCommand.Play) { taken++ }
        until { remote.ui.value.commandFailed }
        assertEquals(0, taken)
        server.dispatcher = working
        remote.send(RemoteCommand.Play) { taken++ }
        until { !remote.ui.value.commandFailed && taken == 1 }
    }

    @Test fun aLinkThatIsGoneIsForgotten() = runBlocking {
        val remote = controller()
        remote.select(it.micheledg.materialious.network.RemoteReceiver("gone0000", "Old", false, null, null))
        until { remote.ui.value.selected == null }
        assertEquals(RemoteLink.Off, remote.ui.value.link)
    }
}
