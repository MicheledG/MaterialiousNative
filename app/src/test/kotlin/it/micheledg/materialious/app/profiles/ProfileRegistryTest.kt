package it.micheledg.materialious.app.profiles

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileRegistryTest {
    private var now = 1_000L
    private var counter = 0
    private val storage = MemoryStorage()
    private val secrets = MemorySecrets()
    private val removed = mutableListOf<String>()

    private fun registry() = ProfileRegistry(storage, secrets, clock = { now }, newId = { "p${++counter}" }, onRemoved = { removed += it })
    private val creds = Credentials("token-1", "key-1")

    @Test
    fun `adding stores the secrets apart from the registry file`() {
        val r = registry()
        val p = r.add("https://yt.example.org/", "alice", creds)
        assertEquals("https://yt.example.org", p.serverUrl)
        assertEquals(p.id, r.state.value.activeId)
        assertEquals(creds, r.credentials(p.id))
        assertFalse(storage.text!!.contains("token-1"))
        assertFalse(storage.text!!.contains("key-1"))
    }

    @Test
    fun `the same account on the same server is refreshed, not listed twice`() {
        val r = registry()
        val first = r.add("https://yt.example.org", "alice", creds)
        val again = r.add("https://YT.example.org/", "Alice", Credentials("token-2", "key-1"))
        assertEquals(first.id, again.id)
        assertEquals(1, r.profiles.size)
        assertEquals("token-2", r.credentials(first.id)!!.token)
    }

    @Test
    fun `two accounts keep separate secrets and the registry survives a restart`() {
        val r = registry()
        val a = r.add("https://yt.example.org", "alice", creds)
        val b = r.add("https://yt.example.org", "bob", Credentials("token-b", "key-b"))
        val reopened = registry()
        assertEquals(listOf(a.id, b.id), reopened.profiles.map { it.id })
        assertEquals(b.id, reopened.state.value.activeId)
        assertEquals("token-b", reopened.credentials(b.id)!!.token)
        assertEquals("token-1", reopened.credentials(a.id)!!.token)
    }

    @Test
    fun `removing erases the secrets and tells the owner of the database`() {
        val r = registry()
        val a = r.add("https://yt.example.org", "alice", creds)
        val b = r.add("https://yt.example.org", "bob", creds)
        r.remove(b.id)
        assertEquals(listOf(a.id), r.profiles.map { it.id })
        assertNull(r.state.value.activeId)
        assertNull(secrets.get(b.id))
        assertEquals(listOf(b.id), removed)
    }

    @Test
    fun `a profile whose secrets are gone is dropped on load`() {
        val r = registry()
        val a = r.add("https://yt.example.org", "alice", creds)
        secrets.delete(a.id)
        assertTrue(registry().profiles.isEmpty())
    }

    @Test
    fun `a PIN is four digits, stored hashed and salted`() {
        val r = registry()
        val a = r.add("https://yt.example.org", "alice", creds)
        assertFalse(ProfileRegistry.isValidPin("123"))
        assertFalse(ProfileRegistry.isValidPin("12a4"))
        r.setPin(a.id, "4821")
        assertFalse(storage.text!!.contains("4821"))
        val b = r.add("https://yt.example.org", "bob", creds)
        r.setPin(b.id, "4821")
        assertNotEquals(r.profile(a.id)!!.pin!!.hash, r.profile(b.id)!!.pin!!.hash)
        assertEquals(PinResult.Ok, r.checkPin(a.id, "4821"))
        assertTrue(r.checkPin(a.id, "0000") is PinResult.Wrong)
    }

    @Test
    fun `three wrong tries make a thirty second wait, then the right PIN works`() {
        val r = registry()
        val a = r.add("https://yt.example.org", "alice", creds)
        r.setPin(a.id, "4821")
        assertEquals(PinResult.Wrong(2), r.checkPin(a.id, "1111"))
        assertEquals(PinResult.Wrong(1), r.checkPin(a.id, "1111"))
        val locked = r.checkPin(a.id, "1111") as PinResult.Locked
        assertEquals(now + 30_000, locked.untilMillis)
        assertTrue(r.checkPin(a.id, "4821") is PinResult.Locked)
        now += 30_001
        assertEquals(PinResult.Ok, r.checkPin(a.id, "4821"))
    }

    @Test
    fun `clearing the PIN opens the profile freely`() {
        val r = registry()
        val a = r.add("https://yt.example.org", "alice", creds)
        r.setPin(a.id, "4821")
        r.clearPin(a.id)
        assertFalse(r.profile(a.id)!!.hasPin)
        assertEquals(PinResult.Ok, r.checkPin(a.id, "0000"))
    }

    @Test
    fun `server addresses are normalised`() {
        assertEquals("https://yt.example.org", ServerUrl.normalize(" yt.example.org/ "))
        assertEquals("http://nas:3000", ServerUrl.normalize("http://nas:3000/"))
        assertNull(ServerUrl.normalize("ftp://x"))
        assertNull(ServerUrl.normalize("not a url"))
        assertNull(ServerUrl.normalize(""))
    }
}
