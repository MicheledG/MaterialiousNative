package it.micheledg.materialious.app.profiles

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

const val DEFAULT_SERVER = "https://yt.miro.micheledg.it"

@Serializable
class PinRecord(val salt: String, val hash: String, val iterations: Int)

/** One account on this device. The session token and master key live in the [SecretStore], never here. */
@Serializable
data class Profile(
    val id: String,
    val label: String,
    val username: String,
    val serverUrl: String,
    val addedAt: Long,
    val pin: PinRecord? = null,
) {
    val hasPin: Boolean get() = pin != null
    val initial: String get() = label.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
}

@Serializable
data class RegistryData(val profiles: List<Profile> = emptyList(), val activeId: String? = null)

@Serializable
data class Credentials(val token: String, val masterKey: String)

/** Where the registry JSON lives. */
interface RegistryStorage {
    fun read(): String?
    fun write(text: String)
}

/** Holds a profile's secrets; on a phone the Keystore-backed implementation encrypts them. */
interface SecretStore {
    fun put(profileId: String, value: String)
    fun get(profileId: String): String?
    fun delete(profileId: String)
}

sealed interface PinResult {
    data object Ok : PinResult
    data class Wrong(val attemptsLeftBeforeWait: Int) : PinResult
    data class Locked(val untilMillis: Long) : PinResult
}

object ServerUrl {
    /** `yt.example.org`, `http://host:3000/` and the like, as an origin; null when it cannot be one. */
    fun normalize(text: String): String? {
        var t = text.trim().trimEnd('/')
        if (t.isEmpty() || t.any { it.isWhitespace() }) return null
        if (!t.contains("://")) t = "https://$t"
        val scheme = t.substringBefore("://")
        if (scheme != "https" && scheme != "http") return null
        val host = t.substringAfter("://").substringBefore('/')
        if (host.isEmpty() || !host.any { it.isLetterOrDigit() }) return null
        return scheme + "://" + t.substringAfter("://")
    }
}

/**
 * The profiles on this device: who they are, which is active, their secrets and PINs.
 * Adding the same account twice (same server and username) refreshes it instead of listing it twice.
 * A PIN keeps a profile from being opened by accident on a shared tablet; it is stored salted and
 * hashed, is checked here and never leaves the device.
 */
class ProfileRegistry(
    private val storage: RegistryStorage,
    private val secrets: SecretStore,
    private val clock: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { java.util.UUID.randomUUID().toString() },
    private val onRemoved: (String) -> Unit = {},
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val _state = MutableStateFlow(load())
    val state: StateFlow<RegistryData> = _state.asStateFlow()

    private val wrongTries = HashMap<String, Int>()
    private val lockedUntil = HashMap<String, Long>()

    private fun load(): RegistryData {
        val text = storage.read() ?: return RegistryData()
        val data = runCatching { json.decodeFromString(RegistryData.serializer(), text) }.getOrDefault(RegistryData())
        // A profile whose secrets are gone cannot sign in any more.
        val alive = data.profiles.filter { secrets.get(it.id) != null }
        return RegistryData(alive, data.activeId?.takeIf { id -> alive.any { it.id == id } })
    }

    private fun commit(data: RegistryData) {
        storage.write(json.encodeToString(RegistryData.serializer(), data))
        _state.value = data
    }

    val profiles: List<Profile> get() = _state.value.profiles
    fun profile(id: String): Profile? = profiles.firstOrNull { it.id == id }

    fun credentials(id: String): Credentials? =
        secrets.get(id)?.let { runCatching { json.decodeFromString(Credentials.serializer(), it) }.getOrNull() }

    /** Adds the account, or refreshes its credentials when this server and username are already here. */
    fun add(serverUrl: String, username: String, credentials: Credentials, label: String? = null): Profile {
        val server = serverUrl.trimEnd('/')
        val existing = profiles.firstOrNull { it.serverUrl.equals(server, true) && it.username.equals(username, true) }
        val profile = existing ?: Profile(newId(), label?.takeIf { it.isNotBlank() } ?: username.ifBlank { server }, username, server, clock())
        secrets.put(profile.id, json.encodeToString(Credentials.serializer(), credentials))
        commit(RegistryData(if (existing == null) profiles + profile else profiles, profile.id))
        return profile
    }

    fun setActive(id: String) {
        if (profile(id) != null) commit(_state.value.copy(activeId = id))
    }

    fun clearActive() = commit(_state.value.copy(activeId = null))

    fun rename(id: String, label: String) = update(id) { it.copy(label = label.trim().ifEmpty { it.label }) }

    /** Forgets the profile: its registry entry and secrets, then whatever [onRemoved] erases (its database). */
    fun remove(id: String) {
        val data = _state.value
        if (data.profiles.none { it.id == id }) return
        secrets.delete(id)
        wrongTries.remove(id)
        lockedUntil.remove(id)
        commit(RegistryData(data.profiles.filterNot { it.id == id }, data.activeId?.takeIf { it != id }))
        onRemoved(id)
    }

    fun setPin(id: String, pin: String) {
        require(isValidPin(pin)) { "A PIN is four digits" }
        val salt = ByteArray(16).also(SecureRandom()::nextBytes)
        val record = PinRecord(b64(salt), b64(hashPin(pin, salt, PIN_ITERATIONS)), PIN_ITERATIONS)
        update(id) { it.copy(pin = record) }
        wrongTries.remove(id)
        lockedUntil.remove(id)
    }

    fun clearPin(id: String) = update(id) { it.copy(pin = null) }

    /** Three wrong tries in a row add a [WAIT_MILLIS] wait: a lock for a shared tablet, not a security boundary. */
    fun checkPin(id: String, pin: String): PinResult {
        val record = profile(id)?.pin ?: return PinResult.Ok
        val now = clock()
        lockedUntil[id]?.let { if (now < it) return PinResult.Locked(it) }
        val actual = hashPin(pin, Base64.getDecoder().decode(record.salt), record.iterations)
        if (MessageDigest.isEqual(actual, Base64.getDecoder().decode(record.hash))) {
            wrongTries.remove(id)
            lockedUntil.remove(id)
            return PinResult.Ok
        }
        val tries = (wrongTries[id] ?: 0) + 1
        if (tries >= TRIES_BEFORE_WAIT) {
            wrongTries[id] = 0
            lockedUntil[id] = now + WAIT_MILLIS
            return PinResult.Locked(now + WAIT_MILLIS)
        }
        wrongTries[id] = tries
        return PinResult.Wrong(TRIES_BEFORE_WAIT - tries)
    }

    private fun update(id: String, change: (Profile) -> Profile) {
        val data = _state.value
        if (data.profiles.none { it.id == id }) return
        commit(data.copy(profiles = data.profiles.map { if (it.id == id) change(it) else it }))
    }

    private fun b64(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)

    companion object {
        const val PIN_ITERATIONS = 120_000
        const val TRIES_BEFORE_WAIT = 3
        const val WAIT_MILLIS = 30_000L

        fun isValidPin(pin: String) = pin.length == 4 && pin.all { it in '0'..'9' }

        fun hashPin(pin: String, salt: ByteArray, iterations: Int): ByteArray =
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(PBEKeySpec(pin.toCharArray(), salt, iterations, 256))
                .encoded
    }
}
