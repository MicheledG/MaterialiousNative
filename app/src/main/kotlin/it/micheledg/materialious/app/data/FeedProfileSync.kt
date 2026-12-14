package it.micheledg.materialious.app.data

import it.micheledg.materialious.feed.Profile
import it.micheledg.materialious.feed.ProfileWire
import it.micheledg.materialious.feed.Profiles
import it.micheledg.materialious.network.AccountClient
import it.micheledg.materialious.network.EncryptedValue
import it.micheledg.materialious.network.SyncedSettings

/** The keyValue rows of the account, as much as the profile sync needs. */
interface KeyValueRows {
    /** Every stored row, or null when the server has no such route (the rows are then asked one by one). */
    fun all(): Map<String, EncryptedValue>?
    fun get(key: String): EncryptedValue?
    fun put(key: String, value: EncryptedValue)
    fun delete(key: String)
}

class AccountKeyValueRows(private val account: AccountClient) : KeyValueRows {
    override fun all() = account.allKeyValues()
    override fun get(key: String) = account.keyValue(key)
    override fun put(key: String, value: EncryptedValue) = account.setKeyValue(key, value)
    override fun delete(key: String) = account.deleteKeyValue(key)
}

/**
 * The profile in the account's keyValue rows, the way the web client keeps it (`feedProfile.0 .. N-1` and
 * `feedProfile.n`), each row sealed with the master key exactly like the synced settings.
 */
class FeedProfileSync(private val rows: KeyValueRows, private val masterKey: ByteArray) {
    private fun open(value: EncryptedValue?): String? = value?.let { SyncedSettings.decrypt(it, masterKey) }

    /** What the account holds: nothing, a profile, or something that could not be read. */
    sealed interface Remote {
        /** The count row is absent (or says 0): no profile was ever stored, or it was cleared. */
        data object Absent : Remote

        data class Found(val profile: Profile) : Remote

        /** Rows are there but do not open (another key, a missing chunk, damaged text): never a reason to write over them. */
        data object Unreadable : Remote
    }

    /** Reads the account's copy; a network or server failure throws. */
    fun read(): Remote {
        val all = rows.all()
        fun raw(key: String): EncryptedValue? = if (all != null) all[key] else rows.get(key)
        val countRow = raw(ProfileWire.COUNT_KEY) ?: return Remote.Absent
        val count = ProfileWire.count(open(countRow)) ?: return Remote.Unreadable
        if (count == 0) return Remote.Absent
        val json = ProfileWire.assemble(count) { open(raw(ProfileWire.chunkKey(it))) } ?: return Remote.Unreadable
        return Profiles.parseStrict(json)?.let(Remote::Found) ?: Remote.Unreadable
    }

    /** The stored profile, null when none is stored or it is incomplete. */
    fun pull(): Profile? = (read() as? Remote.Found)?.profile

    /** Writes [json] (the canonical profile text); chunks the shorter text no longer needs are deleted. */
    fun push(json: String) {
        val previous = ProfileWire.count(open(rows.get(ProfileWire.COUNT_KEY))) ?: 0
        val plain = ProfileWire.rows(json)
        // Chunks first, the count last: a reader never sees a count whose chunks are not all there.
        plain.filterKeys { it != ProfileWire.COUNT_KEY }.forEach { (k, v) -> rows.put(k, SyncedSettings.encrypt(v, masterKey)) }
        rows.put(ProfileWire.COUNT_KEY, SyncedSettings.encrypt(plain.getValue(ProfileWire.COUNT_KEY), masterKey))
        val now = plain.size - 1
        for (i in now until previous) runCatching { rows.delete(ProfileWire.chunkKey(i)) }
    }

    /** Removes the stored profile. */
    fun clear() {
        val previous = ProfileWire.count(open(rows.get(ProfileWire.COUNT_KEY))) ?: 0
        rows.delete(ProfileWire.COUNT_KEY)
        for (i in 0 until previous) runCatching { rows.delete(ProfileWire.chunkKey(i)) }
    }
}
