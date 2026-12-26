package it.micheledg.materialious.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import it.micheledg.materialious.app.data.AppContainer
import it.micheledg.materialious.app.data.ProfileDatabase
import it.micheledg.materialious.app.profiles.Credentials
import it.micheledg.materialious.app.profiles.MemorySecrets
import it.micheledg.materialious.app.profiles.MemoryStorage
import it.micheledg.materialious.app.profiles.PinResult
import it.micheledg.materialious.app.profiles.ProfileRegistry
import it.micheledg.materialious.network.BackendClient
import it.micheledg.materialious.network.Sodium
import it.micheledg.materialious.network.SodiumBase64
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppControllerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val storage = MemoryStorage()
    private val secrets = MemorySecrets()
    private val opened = mutableListOf<String>()
    private val removedDbs = mutableListOf<String>()
    private val key = SodiumBase64.encode(Sodium.randomBytes(32))
    private var counter = 0

    private fun registry() = ProfileRegistry(storage, secrets, newId = { "p${++counter}" })
    private fun container(r: ProfileRegistry = registry()) = AppContainer(r, BackendClient.defaultHttpClient()) { id ->
        opened += id
        Room.inMemoryDatabaseBuilder(context, ProfileDatabase::class.java).allowMainThreadQueries().build()
    }

    private val toClose = mutableListOf<AppContainer>()
    private fun controller(c: AppContainer) = AppController(c) { removedDbs += it }.also { toClose += c }

    @After fun close() = toClose.forEach { it.deactivate() }

    private fun add(r: ProfileRegistry, name: String) = r.add("https://yt.example.org", name, Credentials("tok-$name", key))

    @Test
    fun `no profile asks to add the first`() {
        assertEquals(Screen.Add(first = true), controller(container()).screen.value)
    }

    @Test
    fun `one profile opens at once`() {
        val r = registry(); val p = add(r, "alice")
        val c = container(r)
        assertEquals(Screen.Main, controller(c).screen.value)
        assertEquals(p.id, c.scope.value!!.profile.id)
    }

    @Test
    fun `one profile with a PIN waits for it`() {
        val r = registry(); val p = add(r, "alice"); r.setPin(p.id, "4821")
        val c = container(r); val ctl = controller(c)
        assertEquals(Screen.Pin(p.id), ctl.screen.value)
        assertNull(c.scope.value)
        assertTrue(ctl.submitPin(p.id, "0000") is PinResult.Wrong)
        assertEquals(Screen.Pin(p.id), ctl.screen.value)
        assertEquals(PinResult.Ok, ctl.submitPin(p.id, "4821"))
        assertEquals(Screen.Main, ctl.screen.value)
        assertNotNull(c.scope.value)
    }

    @Test
    fun `several profiles ask which, and switching never asks for credentials`() {
        val r = registry(); val a = add(r, "alice"); val b = add(r, "bob")
        val c = container(r); val ctl = controller(c)
        assertEquals(Screen.Picker, ctl.screen.value)
        ctl.choose(a.id)
        val first = c.scope.value!!
        assertEquals(a.id, first.profile.id)
        ctl.choose(b.id)
        val second = c.scope.value!!
        assertEquals(b.id, second.profile.id)
        assertNotSame(first, second)
        assertEquals(Screen.Main, ctl.screen.value)
        // Each profile got its own database and its own bearer.
        assertEquals(listOf(a.id, b.id), opened)
        assertEquals("tok-alice", first.credentials.token)
        assertEquals("tok-bob", second.credentials.token)
        assertEquals("tok-bob", second.account.sessionToken)
        ctl.choose(a.id)
        assertEquals(a.id, c.scope.value!!.profile.id)
    }

    @Test
    fun `switching to a profile with a PIN asks for it`() {
        val r = registry(); val a = add(r, "alice"); val b = add(r, "bob"); r.setPin(b.id, "1234")
        val c = container(r); val ctl = controller(c)
        ctl.choose(a.id)
        ctl.choose(b.id)
        assertEquals(Screen.Pin(b.id), ctl.screen.value)
        assertEquals(a.id, c.scope.value!!.profile.id)
    }

    @Test
    fun `removing the profile in use leaves the others and erases its database`() {
        val r = registry(); val a = add(r, "alice"); val b = add(r, "bob")
        val c = container(r); val ctl = controller(c)
        ctl.choose(a.id)
        ctl.remove(a.id)
        assertNull(c.scope.value)
        assertEquals(Screen.Picker, ctl.screen.value)
        assertEquals(listOf(a.id), removedDbs)
        assertNull(secrets.get(a.id))
        ctl.remove(b.id)
        assertEquals(Screen.Add(first = true), ctl.screen.value)
    }

    @Test
    fun `adding a profile from the menu returns to the one in use when cancelled`() {
        val r = registry(); val a = add(r, "alice")
        val c = container(r); val ctl = controller(c)
        ctl.startAdd()
        assertEquals(Screen.Add(first = false), ctl.screen.value)
        ctl.cancel()
        assertEquals(Screen.Main, ctl.screen.value)
        assertEquals(a.id, c.scope.value!!.profile.id)
    }

    @Test
    fun `a PIN prompt over a running session cancels back to it, one from the picker to the picker`() {
        val r = registry(); val a = add(r, "alice"); val b = add(r, "bob"); r.setPin(b.id, "1234")
        val c = container(r); val ctl = controller(c)
        ctl.choose(b.id)
        assertEquals(false, ctl.covering)
        ctl.cancelPin()
        assertEquals(Screen.Picker, ctl.screen.value)
        ctl.choose(a.id)
        ctl.choose(b.id)
        assertEquals(true, ctl.covering)
        ctl.cancelPin()
        assertEquals(Screen.Main, ctl.screen.value)
        assertEquals(a.id, c.scope.value!!.profile.id)
        ctl.startAdd()
        assertEquals(true, ctl.covering)
    }

    @Test fun `a link of an account's server or the default one is kept, any other is ignored`() {
        val r = registry()
        add(r, "alice")
        val c = controller(container(r))
        val code = "/link?c=K7M2Q9XA&k=q"
        c.openQrLink("https://evil.example.org$code")
        assertNull(c.qrLink.value)
        c.openQrLink("https://yt.example.org$code")
        assertEquals("https://yt.example.org", c.qrLink.value?.origin)
        c.qrLinkHandled()
        assertNull(c.qrLink.value)
        c.openQrLink("https://yt.miro.micheledg.it$code")
        assertEquals(it.micheledg.materialious.network.LinkKind.SignIn, c.qrLink.value?.target?.kind)
        c.qrLinkHandled()
        c.openQrLink("https://yt.miro.micheledg.it/watch?v=dQw4w9WgXcQ")
        c.openQrLink(null)
        assertNull(c.qrLink.value)
    }

    @Test fun `a device with no account yet takes a code of the default server only`() {
        val c = controller(container())
        c.openQrLink("https://yt.example.org/link?c=K7M2Q9XA&k=q")
        assertNull(c.qrLink.value)
        c.openQrLink("https://yt.miro.micheledg.it/link?c=K7M2Q9XA&k=p")
        assertEquals(it.micheledg.materialious.network.LinkKind.Remote, c.qrLink.value?.target?.kind)
    }

    @Test fun `letting go of a link leaves one that came after it`() {
        val c = controller(container())
        val first = it.micheledg.materialious.app.link.YouTubeLink.ChannelPath("@one")
        val second = it.micheledg.materialious.app.link.YouTubeLink.ChannelPath("@two")
        c.openLink(second)
        c.linkShown(first)
        assertEquals(second, c.link.value)
        c.linkShown(second)
        assertNull(c.link.value)
    }

    @Test fun `what was watched is learned and saved before the switch closes the profile`() {
        val r = registry(); val a = add(r, "alice"); val b = add(r, "bob")
        // The preferences outlive the scope here, so that they can be read after it closed.
        val io = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO)
        val prefs = mutableMapOf<String, it.micheledg.materialious.app.data.LocalPrefs>()
        val c = AppContainer(r, BackendClient.defaultHttpClient(), openPrefs = { id -> prefs.getOrPut(id) { it.micheledg.materialious.app.data.LocalPrefs.temporary(io) } }) {
            Room.inMemoryDatabaseBuilder(context, ProfileDatabase::class.java).allowMainThreadQueries().build()
        }
        val ctl = controller(c)
        ctl.choose(a.id)
        val scope = c.scope.value!!
        scope.onClosing { scope.feedEngine.recordWatch("UCx", "A title about sailing", 500.0, 600.0) }
        ctl.choose(b.id)
        val written = kotlinx.coroutines.runBlocking { prefs.getValue(a.id).feedProfile.first() }
        assertTrue(written.orEmpty().contains("UCx"))
    }

    @Test fun `signing out ends the server session off the caller's thread, once the last write is done`() {
        val server = okhttp3.mockwebserver.MockWebServer().apply { enqueue(okhttp3.mockwebserver.MockResponse()) }
        val r = registry()
        val a = r.add(server.url("/").toString().trimEnd('/'), "alice", Credentials("tok-alice", key))
        val c = container(r); val ctl = controller(c)
        val scope = c.scope.value!!
        val saved = kotlinx.coroutines.CompletableDeferred<Unit>()
        scope.onClosing { scope.writes.launch { saved.await() } }
        ctl.remove(a.id)
        assertNull(c.scope.value)
        assertNull(server.takeRequest(300, java.util.concurrent.TimeUnit.MILLISECONDS))
        saved.complete(Unit)
        val request = server.takeRequest(5, java.util.concurrent.TimeUnit.SECONDS)!!
        assertEquals("DELETE /api/user/logout", "${request.method} ${request.path}")
        assertEquals("Bearer tok-alice", request.getHeader("Authorization"))
        server.shutdown()
    }
}
