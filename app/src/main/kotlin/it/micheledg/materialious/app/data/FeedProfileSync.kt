package it.micheledg.materialious.app.data

import it.micheledg.materialious.feed.FeedConstants
import it.micheledg.materialious.feed.Profile
import it.micheledg.materialious.feed.ProfileWire
import it.micheledg.materialious.feed.Profiles
import it.micheledg.materialious.network.AccountClient
import it.micheledg.materialious.network.EncryptedValue
import it.micheledg.materialious.network.SyncedSettings
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The keyValue rows of the account, as much as the profile sync needs. */
interface KeyValueRows {
    /** Every stored row, or null when the server has no such route (the rows are then asked one by one). */
    fun all(): Map<String, EncryptedValue>?
    fun get(key: String): EncryptedValue?
    fun put(key: String, value: EncryptedValue)
    fun delete(key: String)
    /** Stores and deletes rows in one step; false when the server has no such route (they are then written one by one). */
    fun replace(rows: Map<String, EncryptedValue>, remove: List<String>): Boolean = false
}

class AccountKeyValueRows(private val account: AccountClient) : KeyValueRows {
    override fun all() = account.allKeyValues()
    override fun get(key: String) = account.keyValue(key)
    override fun put(key: String, value: EncryptedValue) = account.setKeyValue(key, value)
    override fun delete(key: String) = account.deleteKeyValue(key)
    override fun replace(rows: Map<String, EncryptedValue>, remove: List<String>) = account.replaceKeyValues(rows, remove)
}

/**
 * The profile in the account's keyValue rows, the way the web client keeps it (`feedProfile.0 .. N-1` and
 * `feedProfile.n`), each row sealed with the master key exactly like the synced settings.
 */
class FeedProfileSync(
    private val rows: KeyValueRows,
    private val masterKey: ByteArray,
    /** Waits before a damaged copy is read again; replaced in tests. */
    private val wait: suspend (millis: Long) -> Unit = { delay(it) },
) {
    private fun open(value: EncryptedValue?): String? = value?.let { SyncedSettings.decrypt(it, masterKey) }

    /** What the account holds: nothing, a profile, a damaged copy, or something that could not be read. */
    sealed interface Remote {
        /** No profile row at all: none was ever stored, or it was cleared. */
        data object Absent : Remote

        /** [chunks] is one past the highest chunk row stored, which may be more than the profile uses. */
        data class Found(val profile: Profile, val chunks: Int = 0) : Remote

        /** Every row opens, but they are not a whole profile: chunks are missing or the text does not parse. */
        data class Damaged(val rows: Map<String, String>, val chunks: Int) : Remote

        /** A row does not open (another key), or the text is a profile of another version: never written over. */
        data object Unreadable : Remote
    }

    /** The stored rows, sealed, by key; without the all rows route they are asked one by one. */
    private fun stored(): Map<String, EncryptedValue> {
        rows.all()?.let { all -> return all.filterKeys { it.startsWith("${ProfileWire.PREFIX}.") } }
        val out = LinkedHashMap<String, EncryptedValue>()
        fun ask(key: String) { rows.get(key)?.let { out[key] = it } }
        ask(ProfileWire.COUNT_KEY)
        val count = ProfileWire.count(open(out[ProfileWire.COUNT_KEY]))
        ask(ProfileWire.chunkKey(0))
        // A whole profile needs the counted chunks; anything else is looked for over every key a profile may take.
        if (count != null && count > 0) (1 until count).forEach { ask(ProfileWire.chunkKey(it)) }
        val whole = count != null && count > 0 && (0 until count).all { ProfileWire.chunkKey(it) in out }
        if (!whole && out.isNotEmpty()) (1 until MAX_CHUNKS).forEach { if (ProfileWire.chunkKey(it) !in out) ask(ProfileWire.chunkKey(it)) }
        return out
    }

    /** Reads the account's copy once; a network or server failure throws. */
    fun read(): Remote {
        val plain = LinkedHashMap<String, String>()
        for ((key, value) in stored()) plain[key] = open(value) ?: return Remote.Unreadable
        if (plain.isEmpty()) return Remote.Absent
        val chunks = plain.keys.mapNotNull { it.removePrefix("${ProfileWire.PREFIX}.").toIntOrNull() }.maxOfOrNull { it + 1 } ?: 0
        val damaged = Remote.Damaged(plain, chunks)
        val count = ProfileWire.count(plain[ProfileWire.COUNT_KEY])?.takeIf { it > 0 } ?: return damaged
        val json = ProfileWire.assemble(count) { plain[ProfileWire.chunkKey(it)] } ?: return damaged
        if (!isJson(json)) return damaged
        return Profiles.parseStrict(json)?.let { Remote.Found(it, chunks) } ?: Remote.Unreadable
    }

    /**
     * [read], and once more after [DAMAGED_WAIT_MS] when the copy is damaged: another device may be in the middle of
     * writing it. A copy that changed meanwhile is left to its writer (null); one that stays the same stays damaged.
     */
    suspend fun settled(): Remote? {
        val first = read()
        if (first !is Remote.Damaged) return first
        wait(DAMAGED_WAIT_MS)
        val again = read()
        return if (again is Remote.Damaged && again.rows != first.rows) null else again
    }

    /** The stored profile, null when none is stored or it is incomplete. */
    fun pull(): Profile? = (read() as? Remote.Found)?.profile

    /**
     * Writes [json] (the canonical profile text) over the [storedChunks] chunk rows the account holds; chunks the text
     * no longer needs are deleted. All rows go in one transaction, every one of them: a subset worked out from an
     * earlier read could mix with another device's write.
     */
    fun push(json: String, storedChunks: Int? = null) {
        val previous = storedChunks ?: ProfileWire.count(open(rows.get(ProfileWire.COUNT_KEY))) ?: 0
        val plain = ProfileWire.rows(json)
        val sealed = plain.mapValues { SyncedSettings.encrypt(it.value, masterKey) }
        val remove = (plain.size - 1 until previous).map(ProfileWire::chunkKey)
        if (rows.replace(sealed, remove)) return
        // Chunks first, the count last: a reader never sees a count whose chunks are not all there.
        sealed.filterKeys { it != ProfileWire.COUNT_KEY }.forEach { (k, v) -> rows.put(k, v) }
        rows.put(ProfileWire.COUNT_KEY, sealed.getValue(ProfileWire.COUNT_KEY))
        remove.forEach { runCatching { rows.delete(it) } }
    }

    /** Removes the stored profile. */
    fun clear() {
        val previous = ProfileWire.count(open(rows.get(ProfileWire.COUNT_KEY))) ?: 0
        rows.delete(ProfileWire.COUNT_KEY)
        for (i in 0 until previous) runCatching { rows.delete(ProfileWire.chunkKey(i)) }
    }

    /** Whether [text] is JSON as the web reads it: the tree reader alone lets bare words through. */
    private fun isJson(text: String): Boolean {
        fun sound(e: JsonElement): Boolean = when (e) {
            is JsonObject -> e.values.all(::sound)
            is JsonArray -> e.all(::sound)
            JsonNull -> true
            is JsonPrimitive -> e.isString || e.content == "true" || e.content == "false" || JSON_NUMBER.matches(e.content)
        }
        return runCatching { sound(Json.parseToJsonElement(text)) }.getOrDefault(false)
    }

    companion object {
        /** A device that writes row by row takes about a second; a copy still damaged after this will stay so. */
        const val DAMAGED_WAIT_MS = 5_000L
        private val MAX_CHUNKS = (FeedConstants.MAX_PROFILE_BYTES + FeedConstants.KEYVALUE_CHUNK - 1) / FeedConstants.KEYVALUE_CHUNK
        private val JSON_NUMBER = Regex("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?")
    }
}
