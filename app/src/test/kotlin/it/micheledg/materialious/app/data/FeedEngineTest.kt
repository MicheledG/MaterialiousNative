package it.micheledg.materialious.app.data

import it.micheledg.materialious.feed.HiddenKind
import it.micheledg.materialious.feed.Priority
import it.micheledg.materialious.feed.Profile
import it.micheledg.materialious.feed.ProfileWire
import it.micheledg.materialious.feed.Profiles
import it.micheledg.materialious.feed.Signals
import it.micheledg.materialious.feed.Takeout
import it.micheledg.materialious.feed.TakeoutInput
import it.micheledg.materialious.network.EncryptedValue
import it.micheledg.materialious.network.Sodium
import it.micheledg.materialious.network.SodiumBase64
import it.micheledg.materialious.network.SyncedSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The account's rows in memory, with the failures a network has. */
class FakeRows : KeyValueRows {
    val rows = LinkedHashMap<String, EncryptedValue>()
    var failReads = false
    var withAllRoute = true
    /** The threads that asked for a read. */
    val readers = LinkedHashSet<Thread>()
    override fun all(): Map<String, EncryptedValue>? { readers += Thread.currentThread(); if (failReads) throw java.io.IOException("offline"); return if (withAllRoute) rows.toMap() else null }
    override fun get(key: String): EncryptedValue? { if (failReads) throw java.io.IOException("offline"); return rows[key] }
    override fun put(key: String, value: EncryptedValue) { puts++; rows[key] = value }
    override fun delete(key: String) { rows.remove(key) }
    /** False stands for a server without the one transaction route. */
    var withReplaceRoute = true
    var replaces = 0
    var puts = 0
    override fun replace(rows: Map<String, EncryptedValue>, remove: List<String>): Boolean {
        if (!withReplaceRoute) return false
        replaces++
        this.rows.putAll(rows)
        remove.forEach(this.rows::remove)
        return true
    }
}

class FeedProfileSyncTest {
    private val key = Sodium.randomBytes(32)
    private val now = 1_796_904_000_000L

    private fun profile(channels: Int): Profile {
        var p = Profile.EMPTY
        for (i in 0 until channels) p = it.micheledg.materialious.feed.Signals.recordWatch(p, "d1", now, it.micheledg.materialious.feed.WatchSignal("UC${"%022d".format(i)}", "title$i word$i", emptyList(), 300.0, 600.0))
        return p
    }

    @Test fun `the rows are the chunks and the count, each sealed and under the server's limit`() {
        val rows = FakeRows()
        val text = Profiles.serialize(profile(300), now)
        FeedProfileSync(rows, key).push(text)
        val n = SyncedSettings.decrypt(rows.rows.getValue(ProfileWire.COUNT_KEY), key)!!.toInt()
        assertEquals((text.length + 1999) / 2000, n)
        assertEquals((0 until n).map { "feedProfile.$it" }.toSet() + "feedProfile.n", rows.rows.keys)
        // The server refuses a cipher over 3000 characters and a nonce over 255.
        assertTrue(rows.rows.values.all { it.cipher.length <= 3000 && it.nonce.length <= 255 })
        // Each chunk opens with the master key into the plain text the web client joins.
        assertEquals(text, (0 until n).joinToString("") { SyncedSettings.decrypt(rows.rows.getValue("feedProfile.$it"), key)!! })
        // A row is sealed as the web client does: url safe base64 without padding.
        assertTrue(rows.rows.values.all { !it.cipher.contains('=') && !it.cipher.contains('+') && !it.cipher.contains('/') })
    }

    @Test fun `a pushed profile reads back, with and without the all rows route`() {
        for (route in listOf(true, false)) {
            val rows = FakeRows().also { it.withAllRoute = route }
            val p = profile(40)
            val sync = FeedProfileSync(rows, key)
            sync.push(Profiles.serialize(p, now))
            assertEquals(Profiles.serialize(p, now), Profiles.serialize(sync.pull()!!, now))
        }
    }

    @Test fun `nothing stored, a missing chunk or the wrong key read as no profile`() {
        val rows = FakeRows()
        val sync = FeedProfileSync(rows, key)
        assertNull(sync.pull())
        sync.push(Profiles.serialize(profile(200), now))
        assertNotNull(sync.pull())
        assertNull(FeedProfileSync(rows, Sodium.randomBytes(32)).pull())
        rows.rows.remove("feedProfile.1")
        assertNull(sync.pull())
    }

    @Test fun `read tells nothing stored from rows that do not open`() {
        val rows = FakeRows()
        val sync = FeedProfileSync(rows, key)
        assertEquals(FeedProfileSync.Remote.Absent, sync.read())
        sync.push(Profiles.serialize(profile(200), now))
        assertTrue(sync.read() is FeedProfileSync.Remote.Found)
        assertEquals(FeedProfileSync.Remote.Unreadable, FeedProfileSync(rows, Sodium.randomBytes(32)).read())
        // Damaged text under a good seal is told apart from a row that does not open.
        val damaged = FakeRows()
        damaged.rows["feedProfile.n"] = SyncedSettings.encrypt("1", key)
        damaged.rows["feedProfile.0"] = SyncedSettings.encrypt("{not a profile", key)
        assertTrue(FeedProfileSync(damaged, key).read() is FeedProfileSync.Remote.Damaged)
        damaged.rows["feedProfile.0"] = SyncedSettings.encrypt("""{"channels":{},"v":2}""", key)
        assertEquals(FeedProfileSync.Remote.Unreadable, FeedProfileSync(damaged, key).read())
        rows.rows.remove("feedProfile.1")
        assertTrue(sync.read() is FeedProfileSync.Remote.Damaged)
    }

    @Test fun `a shorter profile removes the chunks it no longer needs`() {
        val rows = FakeRows()
        val sync = FeedProfileSync(rows, key)
        sync.push(Profiles.serialize(profile(300), now))
        val before = rows.rows.size
        sync.push(Profiles.serialize(profile(5), now))
        assertTrue(rows.rows.size < before)
        assertEquals(5, sync.pull()!!.channels.size)
        sync.clear()
        assertTrue(rows.rows.isEmpty())
    }

    @Test fun `a row the web client wrote opens`() {
        // Sealed here with the same primitive the web client's encryptWithMasterKey uses, as a row of the account.
        val nonce = Sodium.randomBytes(24)
        val plain = Profiles.serialize(profile(3), now)
        val rows = FakeRows()
        rows.rows["feedProfile.0"] = EncryptedValue(SodiumBase64.encode(Sodium.secretBox(plain.toByteArray(), nonce, key)), SodiumBase64.encode(nonce))
        val n2 = Sodium.randomBytes(24)
        rows.rows["feedProfile.n"] = EncryptedValue(SodiumBase64.encode(Sodium.secretBox("1".toByteArray(), n2, key)), SodiumBase64.encode(n2))
        assertEquals(3, FeedProfileSync(rows, key).pull()!!.channels.size)
    }
}

class FeedEngineTest {
    private val scope = CoroutineScope(Dispatchers.IO)
    private val key = Sodium.randomBytes(32)
    private var clock = 1_796_904_000_000L

    @After fun stop() { scope.cancel() }

    private fun engine(prefs: LocalPrefs = LocalPrefs.temporary(scope), rows: FakeRows? = null, wait: suspend (Long) -> Unit = {}) =
        FeedEngine(scope, prefs, rows?.let { FeedProfileSync(it, key, wait) }, clock = { clock }, syncEveryMs = 3_600_000, saveDelayMs = 10)

    @Test fun `what was learned is kept on the device and read back`() = runBlocking {
        val prefs = LocalPrefs.temporary(scope)
        val a = engine(prefs)
        a.start()
        a.recordWatch("UC1", "rust tutorial", 300.0, 600.0)
        a.setPriority("UC2", Priority.Less)
        a.flush()
        val b = engine(prefs)
        b.start()
        assertEquals(Priority.Less, Profiles.priorityOf(b.profile.value, "UC2"))
        assertTrue(b.profile.value.channels.containsKey("UC1"))
        assertEquals(a.deviceId(), b.deviceId())
    }

    @Test fun `the old hidden lists become part of the profile once`() = runBlocking {
        val prefs = LocalPrefs.temporary(scope)
        prefs.hideVideo("v1"); prefs.hideChannel("UC1")
        val e = engine(prefs)
        e.start()
        assertTrue(Profiles.isHidden(e.profile.value, HiddenKind.Videos, "v1"))
        assertTrue(Profiles.isHidden(e.profile.value, HiddenKind.Channels, "UC1"))
        assertEquals(HomeHidden(), prefs.homeHidden.first())
    }

    @Test fun `two devices of one account end with the same profile`() = runBlocking {
        val rows = FakeRows()
        val a = engine(rows = rows); a.start()
        val b = engine(rows = rows); b.start()
        a.recordWatch("UC1", "alpha", 300.0, 600.0); a.setPriority("UC1", Priority.More); a.syncNow()
        clock += 60_000
        b.recordClick("UC1"); b.setDiscovery(80); b.syncNow()
        a.syncNow()
        val pa = Profiles.serialize(a.profile.value, clock)
        assertEquals(pa, Profiles.serialize(b.profile.value, clock))
        assertEquals(80, Profiles.discoveryOf(a.profile.value))
        assertEquals(2, a.profile.value.channels.getValue("UC1").size)
    }

    @Test fun `a failed read never overwrites the account's copy`() = runBlocking {
        val rows = FakeRows()
        val a = engine(rows = rows); a.start()
        a.recordWatch("UC1", "alpha", 300.0, 600.0); a.syncNow()
        val stored = rows.rows.toMap()
        val b = engine(rows = rows); b.start()
        rows.failReads = true
        b.recordWatch("UC2", "beta", 300.0, 600.0); b.syncNow()
        assertEquals(stored.keys, rows.rows.keys)
        assertEquals(stored.mapValues { it.value.cipher }, rows.rows.mapValues { it.value.cipher })
    }

    private fun bigRemote(rows: FakeRows, channels: Int = 400) {
        val p = (0 until channels).fold(Profile.EMPTY) { acc, i ->
            Signals.recordWatch(acc, "tk", clock, it.micheledg.materialious.feed.WatchSignal("UC${"%022d".format(i)}", "title$i word$i", emptyList(), 300.0, 600.0))
        }
        FeedProfileSync(rows, key).push(Profiles.serialize(p, clock))
    }

    @Test fun `the first sync after sign in downloads the account's profile before Home is ready`() = runBlocking {
        val rows = FakeRows(); bigRemote(rows)
        val before = rows.rows.mapValues { it.value.cipher }
        val e = engine(rows = rows)
        e.start()
        assertTrue(e.ready.value)
        assertEquals(400, e.profile.value.channels.size)
        // Nothing needed writing: the account's copy already holds everything.
        assertEquals(before, rows.rows.mapValues { it.value.cipher })
    }

    @Test fun `the account is read off the thread that started the engine`() = runBlocking {
        val rows = FakeRows(); bigRemote(rows, 5)
        engine(rows = rows).start()
        assertTrue(rows.readers.isNotEmpty())
        assertFalse(rows.readers.contains(Thread.currentThread()))
    }

    @Test fun `a small local profile never replaces a bigger one in the account`() = runBlocking {
        val rows = FakeRows(); bigRemote(rows)
        val e = engine(rows = rows)
        e.start()
        e.recordWatch("UC-local", "gamma", 300.0, 600.0)
        e.recordWatch("UC-local2", "delta", 300.0, 600.0)
        e.syncNow()
        val stored = FeedProfileSync(rows, key).pull()!!
        assertEquals(402, stored.channels.size)
        assertEquals(402, e.profile.value.channels.size)
    }

    /** An engine whose sync runs [during] in place of the wait before a damaged copy is read again. */
    private suspend fun waiting(rows: FakeRows, waits: MutableList<Long>, during: suspend (FeedEngine) -> Unit = {}): Pair<FeedEngine, () -> Unit> {
        var armed = false
        lateinit var engine: FeedEngine
        val sync = FeedProfileSync(rows, key) { millis -> if (armed) { waits += millis; during(engine) } }
        engine = FeedEngine(scope, LocalPrefs.temporary(scope), sync, clock = { clock }, syncEveryMs = 3_600_000, saveDelayMs = 10)
        engine.start()
        return engine to { armed = true }
    }

    private fun sealed(rows: FakeRows) = rows.rows.mapValues { it.value.cipher }

    @Test fun `rows that do not open are left alone, not replaced by the local profile`() = runBlocking {
        val rows = FakeRows(); bigRemote(rows)
        val before = sealed(rows)
        val wrongKey = FeedEngine(scope, LocalPrefs.temporary(scope), FeedProfileSync(rows, Sodium.randomBytes(32)), clock = { clock }, syncEveryMs = 3_600_000, saveDelayMs = 10)
        wrongKey.start(); wrongKey.recordWatch("UC1", "alpha", 300.0, 600.0); assertFalse(wrongKey.syncNow())
        assertEquals(before, sealed(rows))
    }

    @Test fun `no stored profile is written whole, in one transaction`() = runBlocking {
        val rows = FakeRows()
        val e = engine(rows = rows); e.start()
        e.recordWatch("UC1", "alpha", 300.0, 600.0); assertTrue(e.syncNow())
        assertEquals(0, rows.puts)
        assertTrue(rows.replaces > 0)
        assertEquals(setOf("UC1"), FeedProfileSync(rows, key).pull()!!.channels.keys)
    }

    @Test fun `a copy that stays damaged is replaced with the local profile, its extra chunks removed`() = runBlocking {
        val rows = FakeRows()
        val waits = mutableListOf<Long>()
        val (e, arm) = waiting(rows, waits)
        // Written after the engine started, so the local profile holds none of it.
        bigRemote(rows)
        rows.rows.remove("feedProfile.3")
        e.recordWatch("UC-local", "alpha", 300.0, 600.0)
        arm()
        assertTrue(e.syncNow())
        assertEquals(listOf(FeedProfileSync.DAMAGED_WAIT_MS), waits)
        val stored = FeedProfileSync(rows, key).read() as FeedProfileSync.Remote.Found
        assertTrue("UC-local" in stored.profile.channels)
        assertEquals(setOf("feedProfile.0", "feedProfile.n"), rows.rows.keys)
    }

    @Test fun `a device that has learned nothing leaves a damaged copy alone`() = runBlocking {
        val rows = FakeRows(); bigRemote(rows)
        rows.rows.remove("feedProfile.3")
        val before = sealed(rows)
        val e = engine(rows = rows, wait = {}); e.start()
        assertFalse(e.syncNow())
        assertEquals(before, sealed(rows))
        // It was read all the same, so this device may learn from its history and repair it.
        assertTrue(e.seedFromHistory(hist("UCa")))
        assertEquals(setOf("UCa"), FeedProfileSync(rows, key).pull()!!.channels.keys)
    }

    @Test fun `a copy that is whole after the wait is merged, with the edits made meanwhile`() = runBlocking {
        val rows = FakeRows(); bigRemote(rows)
        val gap = rows.rows.getValue("feedProfile.3")
        val waits = mutableListOf<Long>()
        val (e, arm) = waiting(rows, waits) { it.recordWatch("UC-during", "beta", 300.0, 600.0); rows.rows["feedProfile.3"] = gap }
        e.recordWatch("UC-local", "alpha", 300.0, 600.0)
        rows.rows.remove("feedProfile.3")
        arm()
        assertTrue(e.syncNow())
        assertEquals(1, waits.size)
        val stored = FeedProfileSync(rows, key).pull()!!
        assertEquals(402, stored.channels.size)
        assertTrue("UC-during" in stored.channels && "UC-local" in stored.channels)
        assertEquals(402, e.profile.value.channels.size)
    }

    @Test fun `a damaged copy that changes during the wait is left to its writer`() = runBlocking {
        val rows = FakeRows(); bigRemote(rows)
        rows.rows.remove("feedProfile.3")
        val (e, arm) = waiting(rows, mutableListOf()) { rows.rows["feedProfile.n"] = SyncedSettings.encrypt("many", key) }
        e.recordWatch("UC-local", "alpha", 300.0, 600.0)
        arm()
        val before = sealed(rows)
        assertFalse(e.syncNow())
        assertEquals(before - "feedProfile.n", sealed(rows) - "feedProfile.n")
        assertFalse(rows.rows.containsKey("feedProfile.3"))
    }

    @Test fun `without the one transaction route the rows are written one by one`() = runBlocking {
        val rows = FakeRows().also { it.withReplaceRoute = false }
        val sync = FeedProfileSync(rows, key)
        bigRemote(rows)
        rows.puts = 0
        val e = engine(rows = rows); e.start()
        e.recordWatch("UC-local", "alpha", 300.0, 600.0); assertTrue(e.syncNow())
        assertEquals(0, rows.replaces)
        assertTrue(rows.puts > 0)
        assertEquals(401, FeedProfileSync(rows, key).pull()!!.channels.size)
    }

    @Test fun `cards shown are counted once a session, kept on the device and forgotten with the profile`() = runBlocking {
        val prefs = LocalPrefs.temporary(scope)
        val a = engine(prefs); a.start()
        a.recordImpression("UC1", "v1"); a.recordImpression("UC1", "v1"); a.flush()
        assertEquals(mapOf("v1" to 1), a.seenCounts())
        val b = engine(prefs); b.start()
        b.recordImpression("UC1", "v1")
        assertEquals(mapOf("v1" to 2), b.seenCounts())
        b.reset()
        assertTrue(b.seenCounts().isEmpty())
        assertTrue(prefs.feedSeen.first() == null)
    }

    @Test fun `a sync that could not read the account is tried again, a reset epoch may shrink the profile`() = runBlocking {
        val rows = FakeRows(); bigRemote(rows)
        rows.failReads = true
        val e = engine(rows = rows); e.start()
        assertFalse(e.syncNow())
        rows.failReads = false
        assertTrue(e.syncNow())
        assertEquals(400, e.profile.value.channels.size)
        e.reset()
        assertTrue(FeedProfileSync(rows, key).pull()!!.channels.isEmpty())
    }

    private fun hist(vararg ch: String) = ch.mapIndexed { i, c ->
        it.micheledg.materialious.feed.HistoryEntry("vid$i-$c".take(11).padEnd(11, 'x'), "Formula race $i", c, c, clock - i * 3_600_000L)
    }

    @Test fun `the app's own history seeds a fresh profile once, after the account's copy was read`() = runBlocking {
        val rows = FakeRows()
        val e = engine(rows = rows); e.start()
        assertTrue(e.seedFromHistory(hist("UCa", "UCb")))
        assertEquals(setOf("UCa", "UCb"), e.profile.value.channels.keys)
        assertTrue(e.profile.value.seeded > 0)
        // It reached the account, and a second attempt with other history changes nothing.
        assertEquals(setOf("UCa", "UCb"), FeedProfileSync(rows, key).pull()!!.channels.keys)
        assertFalse(e.seedFromHistory(hist("UCc")))
        assertFalse(e.profile.value.channels.containsKey("UCc"))
        assertFalse(engine(rows = rows).also { it.start() }.seedFromHistory(hist("UCd")))
    }

    @Test fun `no seed from history before the account was read, when empty, or when the account already has channels`() = runBlocking {
        val rows = FakeRows(); bigRemote(rows, 3)
        rows.failReads = true
        val offline = engine(rows = rows); offline.start()
        assertFalse(offline.seedFromHistory(hist("UCa")))
        rows.failReads = false
        assertFalse(offline.seedFromHistory(emptyList()))
        offline.syncNow()
        assertFalse(offline.seedFromHistory(hist("UCa")))
        assertEquals(3, offline.profile.value.channels.size)
    }

    @Test fun `without an account the profile stays local`() = runBlocking {
        val e = engine()
        e.start()
        e.recordWatch("UC1", "alpha", 300.0, 600.0)
        e.syncNow()
        assertFalse(e.profile.value.channels.isEmpty())
    }

    @Test fun `importing a Takeout export seeds the profile and importing it again changes nothing`() = runBlocking {
        val e = engine()
        e.start()
        val history = """[{"header":"YouTube","title":"Watched Rust tutorial","titleUrl":"https://www.youtube.com/watch?v=aaaaaaaaaa1","subtitles":[{"name":"A","url":"https://www.youtube.com/channel/UCaaaaaaaaaaaaaaaaaaaaaa"}],"time":"2026-12-05T10:00:00.000Z"}]"""
        val seed = Takeout.buildSeed(TakeoutInput(history), clock)
        val summary = e.importTakeout(seed)
        assertEquals(1, summary.videos)
        assertEquals(1, summary.channels)
        val once = Profiles.serialize(e.profile.value, clock)
        e.importTakeout(seed)
        assertEquals(once, Profiles.serialize(e.profile.value, clock))
    }

    @Test fun `reset forgets what was learned, keeps the preferences and reaches the account`() = runBlocking {
        val rows = FakeRows()
        val e = engine(rows = rows); e.start()
        e.recordWatch("UC1", "alpha", 300.0, 600.0); e.setPriority("UC1", Priority.Never); e.syncNow()
        e.reset()
        val p = e.profile.value
        assertTrue(p.channels.isEmpty() && p.topics.isEmpty())
        assertTrue(p.epoch > 0)
        assertEquals(Priority.Never, Profiles.priorityOf(p, "UC1"))
        // Another device still holding the old signals adopts the epoch and loses them.
        val stale = Signals.recordClick(Profile.EMPTY, "other", clock - 1000, "UC1")
        assertTrue(Profiles.merge(stale, p).channels.isEmpty())
        assertEquals(p.epoch, Profiles.parse(Profiles.serialize(Profiles.merge(stale, p), clock)).epoch)
    }

    @Test fun `hiding a channel can be taken back and the hidden channels reset`() = runBlocking {
        val e = engine(); e.start()
        e.hideChannel("UC1"); e.hideChannel("UC2")
        assertTrue(Profiles.isHidden(e.profile.value, HiddenKind.Channels, "UC1"))
        e.hideChannel("UC1", hidden = false)
        assertFalse(Profiles.isHidden(e.profile.value, HiddenKind.Channels, "UC1"))
        e.resetHiddenChannels()
        assertFalse(Profiles.isHidden(e.profile.value, HiddenKind.Channels, "UC2"))
    }

    @Test fun `not interested hides the video, steps the channel down twice to never and takes weight from known topics`() = runBlocking {
        val e = engine(); e.start()
        e.recordWatch("UCwatched", "formula qualifying highlights", 540.0, 600.0)
        val before = Profiles.topicWeights(e.profile.value, clock).getValue("formula")
        e.notInterested("v1", "UCx", "Formula qualifying drama")
        assertTrue(Profiles.isHidden(e.profile.value, HiddenKind.Videos, "v1"))
        assertEquals(Priority.Less, Profiles.priorityOf(e.profile.value, "UCx"))
        assertTrue(Profiles.topicWeights(e.profile.value, clock).getValue("formula") < before)
        e.notInterested("v2", "UCx", "Another stream")
        assertEquals(Priority.Never, Profiles.priorityOf(e.profile.value, "UCx"))
    }

    @Test fun `not interested can be taken back`() = runBlocking {
        val e = engine(); e.start()
        e.setPriority("UCx", Priority.More)
        val undo = e.notInterested("v1", "UCx", "Some title")
        assertEquals(Priority.Less, Profiles.priorityOf(e.profile.value, "UCx"))
        undo()
        assertFalse(Profiles.isHidden(e.profile.value, HiddenKind.Videos, "v1"))
        assertEquals(Priority.More, Profiles.priorityOf(e.profile.value, "UCx"))
    }

    @Test fun `don't recommend sets never at once and resetting the hidden channels brings the channel back`() = runBlocking {
        val e = engine(); e.start()
        val undo = e.dontRecommend("UCy")
        assertEquals(Priority.Never, Profiles.priorityOf(e.profile.value, "UCy"))
        assertTrue(Profiles.isHidden(e.profile.value, HiddenKind.Channels, "UCy"))
        undo()
        assertEquals(Priority.Normal, Profiles.priorityOf(e.profile.value, "UCy"))
        e.dontRecommend("UCz")
        e.resetHiddenChannels()
        assertEquals(Priority.Normal, Profiles.priorityOf(e.profile.value, "UCz"))
        assertFalse(Profiles.isHidden(e.profile.value, HiddenKind.Channels, "UCz"))
    }
}

class TakeoutImportTest {
    private val history = """[{"header":"YouTube","title":"Watched Rust tutorial","titleUrl":"https://www.youtube.com/watch?v=aaaaaaaaaa1","subtitles":[{"name":"A","url":"https://www.youtube.com/channel/UCaaaaaaaaaaaaaaaaaaaaaa"}],"time":"2026-12-05T10:00:00.000Z"}]"""
    private val now = 1_796_904_000_000L

    private fun file(name: String, text: String) = PickedFile(name) { text.byteInputStream() }

    @Test fun `a whole zip, loose files and a wrong pick`() {
        val zipped = java.io.ByteArrayOutputStream().also { out ->
            java.util.zip.ZipOutputStream(out).use { z -> z.putNextEntry(java.util.zip.ZipEntry("Takeout/YouTube and YouTube Music/history/watch-history.json")); z.write(history.toByteArray()); z.closeEntry() }
        }.toByteArray()
        assertEquals(1, TakeoutImport.read(listOf(PickedFile("takeout.zip") { zipped.inputStream() }), now)!!.stats.historyEntries)
        assertEquals(1, TakeoutImport.read(listOf(file("watch-history.json", history), file("subscriptions.csv", "")), now)!!.stats.historyEntries)
        assertNull(TakeoutImport.read(listOf(file("notes.txt", "hello")), now))
        assertNull(TakeoutImport.read(listOf(file("subscriptions.csv", "UCaaaaaaaaaaaaaaaaaaaaaa,x,A")), now))
    }
}
