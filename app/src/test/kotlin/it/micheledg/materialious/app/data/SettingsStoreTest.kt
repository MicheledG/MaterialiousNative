package it.micheledg.materialious.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import it.micheledg.materialious.app.profiles.Credentials
import it.micheledg.materialious.app.profiles.Profile
import it.micheledg.materialious.network.SponsorBlockCategories
import it.micheledg.materialious.network.SponsorChoice
import it.micheledg.materialious.network.BackendClient
import it.micheledg.materialious.network.CaptionAction
import it.micheledg.materialious.network.CaptionRuleSpec
import it.micheledg.materialious.network.EncryptedValue
import it.micheledg.materialious.network.Sodium
import it.micheledg.materialious.network.SodiumBase64
import it.micheledg.materialious.network.SyncedSettings
import it.micheledg.materialious.settings.CaptionBackground
import it.micheledg.materialious.settings.CaptionSize
import it.micheledg.materialious.settings.SettingsState
import it.micheledg.materialious.settings.StartTab
import it.micheledg.materialious.settings.ThemeMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.LinkedBlockingQueue

/** A fake account that keeps keyValue rows sealed, the way the real route does. */
private class FakeAccount(private val key: ByteArray) : Dispatcher() {
    val rows = ConcurrentHashMap<String, Pair<String, String>>()
    val writes = LinkedBlockingQueue<String>()
    /** What a write is refused with; null takes it. */
    @Volatile var refuse: MockResponse? = null
    val refused = LinkedBlockingQueue<String>()
    override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        return when {
            request.method == "POST" && path.startsWith("/api/user/keyValue/") -> {
                val k = path.substringAfterLast('/')
                refuse?.let { refused.put(k); return it }
                val o = Json.parseToJsonElement(request.body.readUtf8()).jsonObject
                rows[k] = o["valueCipher"]!!.jsonPrimitive.content to o["valueNonce"]!!.jsonPrimitive.content
                writes.put(k)
                MockResponse().setResponseCode(200)
            }
            request.method == "GET" && path == "/api/user/keyValue" -> {
                val body = rows.entries.joinToString(",", "[", "]") { (k, v) -> """{"key":"$k","valueCipher":"${v.first}","valueNonce":"${v.second}"}""" }
                MockResponse().setBody(body)
            }
            path == "/api/user/playlists" -> MockResponse().setBody("[]")
            else -> MockResponse().setResponseCode(404)
        }
    }

    fun text(k: String): String? = rows[k]?.let { (c, n) -> SyncedSettings.decrypt(EncryptedValue(c, n), key) }
    fun put(k: String, text: String) { val e = SyncedSettings.encrypt(text, key); rows[k] = e.cipher to e.nonce }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SettingsStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val masterKey = Sodium.randomBytes(32)
    private val server = MockWebServer()
    private val account = FakeAccount(masterKey).also { server.dispatcher = it }
    private val scopes = mutableListOf<ProfileScope>()

    private fun scope(id: String = "p1", prefs: LocalPrefs? = null): ProfileScope {
        val profile = Profile(id, id, "alice", server.url("/").toString().trimEnd('/'), 0)
        val db = Room.inMemoryDatabaseBuilder(context, ProfileDatabase::class.java).allowMainThreadQueries().build()
        return ProfileScope(profile, Credentials("tok", SodiumBase64.encode(masterKey)), db, BackendClient.defaultHttpClient(), localPrefs = prefs).also { scopes += it }
    }

    @After fun close() { scopes.forEach { it.close() }; server.shutdown() }

    @Test
    fun `a write of where a video was left is not cancelled by closing the profile`() = runBlocking {
        val s = scope()
        val answer = kotlinx.coroutines.CompletableDeferred<Unit>()
        var written = false
        val write = s.writes.launch { answer.await(); written = true }
        s.close()
        scopes -= s
        answer.complete(Unit)
        write.join()
        assertTrue(written)
    }

    @Test
    fun `a changed setting is cached at once and sent sealed in the web's text form`() = runBlocking {
        val s = scope()
        val old = s.settingsState.first()
        val new = old.copy(
            quality = 720, autoplayNext = true, speed = 1.25f, resume = false, sponsorBlock = false, deArrow = true, hideShorts = true,
            captionRules = listOf(CaptionRuleSpec("de", CaptionAction.Translate, "it")), themeMode = ThemeMode.Dark,
        )
        s.saveSettings(old, new)
        val back = s.settingsState.first()
        assertEquals(new.copy(), back)
        repeat(9) { assertNotNull(account.writes.poll(5, TimeUnit.SECONDS)) }
        assertEquals("720", account.text("defaultQuality"))
        assertEquals("true", account.text("autoplayNextByDefault"))
        assertEquals("1.25", account.text("defaultPlaybackSpeed"))
        assertEquals("false", account.text("savePlaybackPosition"))
        assertEquals("false", account.text("sponsorBlock"))
        assertEquals("true", account.text("deArrowEnabled"))
        assertEquals("true", account.text("hideShorts"))
        assertEquals("true", account.text("darkMode"))
        assertEquals("""{"v":1,"rules":[{"match":"de","action":"translate","lang":"it"}]}""", account.text("captionRules"))
    }

    @Test
    fun `the channel order is sent in the web's text form and a refresh reads it back`() = runBlocking {
        val s = scope()
        assertEquals("relevant", s.settings.first().subscriptionsOrder)
        s.setSubscriptionsOrder("new")
        assertNotNull(account.writes.poll(5, TimeUnit.SECONDS))
        assertEquals("new", account.text("subscriptionsOrder"))
        assertEquals("new", s.settings.first().subscriptionsOrder)
        account.put("subscriptionsOrder", "name")
        s.refreshSettings()
        assertEquals("name", s.settings.first().subscriptionsOrder)
    }

    @Test
    fun `an account with no channel order, or an unreadable one, leaves the local choice alone`() = runBlocking {
        val s = scope()
        s.setSubscriptionsOrder("name")
        assertNotNull(account.writes.poll(5, TimeUnit.SECONDS))
        account.rows.remove("subscriptionsOrder")
        s.refreshSettings()
        assertEquals("name", s.settings.first().subscriptionsOrder)
        account.put("subscriptionsOrder", "sideways")
        s.refreshSettings()
        assertEquals("name", s.settings.first().subscriptionsOrder)
        s.setSubscriptionsOrder("sideways")
        assertEquals("name", s.settings.first().subscriptionsOrder)
    }

    @Test
    fun `a category choice is written onto the stored document and timeline entries survive`() = runBlocking {
        val s = scope()
        val first = s.settingsState.first()
        assertEquals(SponsorBlockCategories.DEFAULTS, first.sponsorChoices)
        s.saveSettings(first, first.copy(sponsorChoices = first.sponsorChoices + ("intro" to SponsorChoice.Manual) - "sponsor"))
        assertNotNull(account.writes.poll(5, TimeUnit.SECONDS))
        assertEquals("""{"selfpromo":"automatic","interaction":"automatic","intro":"manual"}""", account.text("sponsorBlockCategoriesv2"))
        assertEquals(mapOf("selfpromo" to SponsorChoice.Automatic, "interaction" to SponsorChoice.Automatic, "intro" to SponsorChoice.Manual), s.settingsState.first().sponsorChoices)
    }

    @Test
    fun `device-only values stay out of the account and out of other profiles`() = runBlocking {
        val a = scope("a"); val b = scope("b")
        val old = a.settingsState.first()
        a.saveSettings(old, old.copy(dynamicColor = false, startTab = StartTab.Channels, backgroundPlay = false, pictureInPicture = false, captionSize = CaptionSize.Small))
        val got = a.settingsState.first()
        assertEquals(false, got.dynamicColor)
        assertEquals(StartTab.Channels, got.startTab)
        assertEquals(false, got.backgroundPlay)
        assertEquals(CaptionSize.Small, got.captionSize)
        assertEquals(CaptionSize.Medium, b.settingsState.first().captionSize)
        assertTrue(b.settingsState.first().dynamicColor)
        assertEquals(StartTab.Home, b.settingsState.first().startTab)
        assertTrue(account.rows.isEmpty())
    }

    @Test
    fun `choosing system after a stored dark mode is kept as the device's choice`() = runBlocking {
        val s = scope()
        s.db.settings().upsert(listOf(SettingEntity("darkMode", "true", 0)))
        val old = s.settingsState.first()
        assertEquals(ThemeMode.Dark, old.themeMode)
        s.saveSettings(old, old.copy(themeMode = ThemeMode.System))
        assertEquals(ThemeMode.System, s.settingsState.first().themeMode)
    }

    @Test
    fun `refresh reads every key in one request and a key set on the web shows up`() = runBlocking {
        account.put("defaultPlaybackSpeed", "1.5")
        account.put("captionRules", """{"v":1,"rules":[{"match":"*","action":"auto","lang":"fr"}]}""")
        account.put("subtitleSettings", """{"fontSize":6,"color":"#ffffff","backgroundColor":"rgba(0, 0, 0, 0)","textShadow":"none","offset":0,"backgroundOpacity":0}""")
        val s = scope()
        s.refreshSettings()
        val st = s.settingsState.first()
        assertEquals(1.5f, st.speed)
        assertEquals(listOf(CaptionRuleSpec("*", CaptionAction.Auto, "fr")), st.captionRules)
        // Chosen for another screen: this device keeps its own size.
        assertEquals(CaptionSize.Medium, st.captionSize)
        assertEquals(CaptionBackground.None, st.captionBackground)
    }

    @Test
    fun `coming back after time away reads the playlists and the settings again`() = runBlocking {
        account.put("defaultPlaybackSpeed", "1.5")
        val s = scope()
        val playlists = s.dataServices(s.settings.first()).playlists
        s.backFromAway().join()
        assertEquals(1, playlists.changes.value)
        assertEquals(1.5f, s.settingsState.first().speed)
    }

    @Test
    fun `a failed push keeps the local value`() = runBlocking {
        server.dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest) = MockResponse().setResponseCode(500) }
        val s = scope()
        val old = s.settingsState.first()
        s.saveSettings(old, old.copy(speed = 2f))
        assertEquals(2f, s.settingsState.first().speed)
    }

    @Test
    fun `caption style changes keep the other subtitle fields the web wrote`() {
        val json = SettingsMapping.subtitleJson(
            """{"fontSize":4.5,"color":"#ffff00","backgroundColor":"rgba(10, 20, 30, 0.8)","textShadow":"none","offset":2,"fontFamily":"serif","alignment":"start","backgroundOpacity":0.8}""",
            CaptionBackground.Solid,
        )
        val o = Json.parseToJsonElement(json).jsonObject
        assertEquals("4.5", o["fontSize"]!!.jsonPrimitive.content)
        assertEquals("1.0", o["backgroundOpacity"]!!.jsonPrimitive.content)
        assertEquals("rgba(10, 20, 30, 1.0)", o["backgroundColor"]!!.jsonPrimitive.content)
        assertEquals("#ffff00", o["color"]!!.jsonPrimitive.content)
        assertEquals("serif", o["fontFamily"]!!.jsonPrimitive.content)
        assertEquals("start", o["alignment"]!!.jsonPrimitive.content)
        // With nothing stored the web's own defaults fill the rest.
        val fresh = Json.parseToJsonElement(SettingsMapping.subtitleJson(null, CaptionBackground.Medium)).jsonObject
        assertEquals("3", fresh["fontSize"]!!.jsonPrimitive.content)
        assertEquals("#ffffff", fresh["color"]!!.jsonPrimitive.content)
    }

    @Test
    fun `a setting the account did not take is kept by a refresh and sent by the first one that can`() = runBlocking {
        account.put("defaultPlaybackSpeed", "1.5")
        account.refuse = MockResponse().setResponseCode(503)
        val s = scope()
        s.refreshSettings()
        val old = s.settingsState.first()
        s.saveSettings(old, old.copy(speed = 2f, hideShorts = true))
        assertEquals(2, listOfNotNull(account.refused.poll(5, TimeUnit.SECONDS), account.refused.poll(5, TimeUnit.SECONDS)).size)
        s.refreshSettings()
        assertEquals(2f, s.settingsState.first().speed)
        assertTrue(s.settingsState.first().hideShorts)
        assertEquals("1.5", account.text("defaultPlaybackSpeed"))
        account.refuse = null
        s.refreshSettings()
        assertEquals("2", account.text("defaultPlaybackSpeed"))
        assertEquals("true", account.text("hideShorts"))
        assertEquals(emptySet<String>(), s.localPrefs.unsentSettings.first())
        // Taken: from here the account's value counts again.
        account.put("defaultPlaybackSpeed", "1.25")
        s.refreshSettings()
        assertEquals(1.25f, s.settingsState.first().speed)
    }

    @Test
    fun `a Takeout import belongs to the profile, says what it found and is forgotten on request`() = runBlocking {
        val s = scope()
        val history = """[{"header":"YouTube","title":"Watched Rust tutorial","titleUrl":"https://www.youtube.com/watch?v=aaaaaaaaaa1","subtitles":[{"name":"A","url":"https://www.youtube.com/channel/UCaaaaaaaaaaaaaaaaaaaaaa"}],"time":"2026-12-05T10:00:00.000Z"}]"""
        s.importTakeout { listOf(PickedFile("watch-history.json") { history.byteInputStream() }) }
        assertEquals(1, s.takeout.first { !it.importing }.imported?.videos)
        assertTrue(s.feedEngine.profile.value.channels.isNotEmpty())
        s.importTakeout { listOf(PickedFile("notes.txt") { "hello".byteInputStream() }) }
        assertEquals(TakeoutState(failed = true), s.takeout.first { !it.importing })
        s.forgetTakeout()
        assertEquals(TakeoutState(), s.takeout.value)
    }
}
