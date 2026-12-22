package it.micheledg.materialious.network

import java.net.URLEncoder
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** The backend's answer to `GET /api/config`, the fields a client acts on. */
data class ServerConfig(
    val backend: String?,
    val version: String?,
    val internalAuth: Boolean,
    val quickConnect: Boolean,
    val requireAuth: Boolean,
    val registrationAllowed: Boolean,
    val captchaDisabled: Boolean,
) {
    val isMaterialious: Boolean get() = backend == "materialious"

    companion object {
        fun parse(text: String): ServerConfig {
            val o = Json.parseToJsonElement(text).jsonObject
            fun flag(k: String) = o[k]?.jsonPrimitive?.contentOrNull == "true"
            return ServerConfig(
                backend = o["backend"]?.jsonPrimitive?.contentOrNull,
                version = o["version"]?.jsonPrimitive?.contentOrNull,
                internalAuth = flag("internalAuth"),
                quickConnect = flag("quickConnect"),
                requireAuth = flag("requireAuth"),
                registrationAllowed = flag("registrationAllowed"),
                captchaDisabled = flag("captchaDisabled"),
            )
        }
    }
}

/** A Quick Connect code this device shows, with the key pair that opens what comes back. */
class QuickConnectPairing(val code: String, val expiresAtMillis: Long, val keyPair: KeyPair)

/** What a signed-in device sends to a device showing a code (the web client's `QuickConnectCredentials`). */
@Serializable
data class QuickConnectCredentials(val token: String, val masterKey: String, val username: String? = null)

class EncryptedValue(val cipher: String, val nonce: String)

enum class QuickConnectPhase { Pending, Awaiting, Completed }

/** What `GET /api/user/quickConnect/<code>` says; [receiverPublicKey] is only sent to a signed-in caller. */
class QuickConnectStatus(val phase: QuickConnectPhase, val receiverPublicKey: String?)

sealed interface QuickConnectSend {
    data object Sent : QuickConnectSend

    /** No screen is waiting for that code (it expired, or it is not one that shows a code). */
    data object Unknown : QuickConnectSend
    data object Failed : QuickConnectSend
}

sealed interface ReceiverRegistration {
    class Registered(val pairing: QuickConnectPairing) : ReceiverRegistration
    data object NotFound : ReceiverRegistration
    data object Taken : ReceiverRegistration
    data object CaptchaRefused : ReceiverRegistration
}

/** What a password account's two Argon2id derivations produce; kept only while a sign-in is under way. */
class PasswordKeys(val username: String, val loginHash: ByteArray, val decryptionKey: ByteArray) {
    fun wipe() {
        loginHash.fill(0)
        decryptionKey.fill(0)
    }
}

sealed interface PasswordSignIn {
    /** [masterKey] is what the profile stores next to [token]: the account's master key in the web client's base64. */
    class Success(val token: String, val masterKey: String) : PasswordSignIn

    /** The password was right and a six digit code is needed; ask for it and call again. */
    data object TwoFactorRequired : PasswordSignIn

    /** Wrong user name, password or two factor code. */
    data object Rejected : PasswordSignIn

    /** The sign-in proof of work was refused; a new attempt gets a new challenge. */
    data object CaptchaRefused : PasswordSignIn
}

/**
 * The Materialious account routes one profile uses: Quick Connect (receiving side), who am I,
 * synced settings. One instance per profile, because the bearer is per profile.
 */
class AccountClient(
    baseUrl: String,
    var sessionToken: String? = null,
    private val http: OkHttpClient = BackendClient.defaultHttpClient(),
    private val json: Json = Json { ignoreUnknownKeys = true },
) {
    val baseUrl: String = baseUrl.trimEnd('/')

    private fun call(path: String, method: String = "GET", body: String? = null, bearer: Boolean = true): Pair<Int, String> {
        val b = Request.Builder().url(baseUrl + path)
        if (bearer) sessionToken?.let { b.header("Authorization", "Bearer $it") }
        b.method(method, body?.toRequestBody("application/json".toMediaType()) ?: if (method == "GET" || method == "HEAD") null else ByteArray(0).toRequestBody("application/json".toMediaType()))
        return http.newCall(b.build()).execute().use { it.code to it.body.string() }
    }

    private fun fail(what: String, code: Int): Nothing = throw BackendException("$what answered $code", code)

    fun config(): ServerConfig {
        val (code, text) = call("/api/config", bearer = false)
        if (code != 200) fail("GET /api/config", code)
        return ServerConfig.parse(text)
    }

    /** `POST /api/user/quickConnect/pair`: a code of this device's own; no captcha, no session. */
    fun startQuickConnect(): QuickConnectPairing {
        val keys = Sodium.boxKeyPair()
        val (code, text) = call(
            "/api/user/quickConnect/pair", "POST",
            buildJsonObject { put("publicKey", SodiumBase64.encode(keys.publicKey)) }.toString(),
            bearer = false,
        )
        if (code != 200) fail("POST /api/user/quickConnect/pair", code)
        val o = json.parseToJsonElement(text).jsonObject
        val expires = o.getValue("expires").jsonPrimitive.content
        return QuickConnectPairing(
            o.getValue("code").jsonPrimitive.content,
            java.time.Instant.parse(expires).toEpochMilli(),
            keys,
        )
    }

    /** What a signed-in device sent to [pairing]'s code, or null while nothing has arrived (or the code is gone). */
    fun pollQuickConnect(pairing: QuickConnectPairing): QuickConnectCredentials? {
        val (code, text) = call("/api/user/quickConnect/${enc(pairing.code)}/credentials", bearer = false)
        if (code == 404) return null
        if (code != 200) fail("GET quickConnect credentials", code)
        val cipher = json.parseToJsonElement(text).jsonObject["cipher"]?.jsonPrimitive?.contentOrNull ?: return null
        val plain = Sodium.sealOpen(SodiumBase64.decode(cipher), pairing.keyPair.publicKey, pairing.keyPair.privateKey) ?: return null
        return json.decodeFromString(QuickConnectCredentials.serializer(), plain.toString(Charsets.UTF_8))
    }

    /** False once the code has expired or been deleted. */
    fun quickConnectAlive(code: String): Boolean {
        val (status, _) = call("/api/user/quickConnect/${enc(code)}", bearer = false)
        return status == 200
    }

    fun cancelQuickConnect(code: String) {
        runCatching { call("/api/user/quickConnect/${enc(code)}", "DELETE", bearer = false) }
    }

    /** `GET /api/user/quickConnect/<code>`; null when the code is gone. */
    fun quickConnectStatus(code: String): QuickConnectStatus? {
        val (status, text) = call("/api/user/quickConnect/${enc(QrLink.normalizeCode(code))}")
        if (status == 404) return null
        if (status != 200) fail("GET quickConnect status", status)
        val o = json.parseToJsonElement(text).jsonObject
        val phase = when (o["status"]?.jsonPrimitive?.contentOrNull) {
            "completed" -> QuickConnectPhase.Completed
            "awaiting" -> QuickConnectPhase.Awaiting
            else -> QuickConnectPhase.Pending
        }
        return QuickConnectStatus(phase, o["receiverPublicKey"]?.jsonPrimitive?.contentOrNull)
    }

    /**
     * Sends this device's sign-in to the screen showing [code], the way the web client does: a session of its own for the
     * other device (so either can sign out without ending the other), sealed with the key the screen registered with the code.
     * [masterKey] is the account's master key in the web client's base64.
     */
    fun sendQuickConnect(code: String, masterKey: String): QuickConnectSend {
        val normalized = QrLink.normalizeCode(code)
        val receiver = quickConnectStatus(normalized)?.receiverPublicKey ?: return QuickConnectSend.Unknown
        val (made, sessionText) = call("/api/user/session", "POST")
        if (made != 200) return QuickConnectSend.Failed
        val token = json.parseToJsonElement(sessionText).jsonObject["token"]?.jsonPrimitive?.contentOrNull ?: return QuickConnectSend.Failed
        val name = runCatching { me() }.getOrNull()
        val payload = json.encodeToString(QuickConnectCredentials.serializer(), QuickConnectCredentials(token, masterKey, name))
        val cipher = Sodium.sealBox(payload.toByteArray(Charsets.UTF_8), SodiumBase64.decode(receiver))
        val (stored, _) = call(
            "/api/user/quickConnect/${enc(normalized)}/credentials", "POST",
            buildJsonObject { put("cipher", SodiumBase64.encode(cipher)) }.toString(),
        )
        return if (stored in 200..299) QuickConnectSend.Sent else QuickConnectSend.Failed
    }

    /**
     * A signed-out device joining a code a signed-in device shows: registers a key of its own with the code (a sign-in
     * proof of work first unless [captchaDisabled]); the credentials are then read with [pollQuickConnect].
     */
    fun registerQuickConnectReceiver(code: String, expiresAtMillis: Long, captchaDisabled: Boolean): ReceiverRegistration {
        val normalized = QrLink.normalizeCode(code)
        val keys = Sodium.boxKeyPair()
        val captcha = if (captchaDisabled) null else solveCaptcha()
        val body = buildJsonObject {
            put("publicKey", SodiumBase64.encode(keys.publicKey))
            put("captchaPayload", captcha ?: kotlinx.serialization.json.JsonNull)
        }.toString()
        val (status, _) = call("/api/user/quickConnect/${enc(normalized)}/receiver", "POST", body, bearer = false)
        return when (status) {
            200 -> ReceiverRegistration.Registered(QuickConnectPairing(normalized, expiresAtMillis, keys))
            404 -> ReceiverRegistration.NotFound
            409 -> ReceiverRegistration.Taken
            400 -> ReceiverRegistration.CaptchaRefused
            else -> fail("POST quickConnect receiver", status)
        }
    }

    /** `DELETE /api/user/session/others`: ends every session of the account but this one; the number of sessions ended. */
    fun revokeOtherSessions(): Int {
        val (code, text) = call("/api/user/session/others", "DELETE")
        if (code != 200) fail("DELETE /api/user/session/others", code)
        return runCatching { json.parseToJsonElement(text).jsonObject["sessions"]?.jsonPrimitive?.contentOrNull?.toInt() }.getOrNull() ?: 0
    }

    /**
     * The two Argon2id derivations of a password sign-in (the account's salts come from
     * `GET /api/user/<name>/public`). Heavy: [argon] decides where the memory comes from.
     */
    fun deriveKeys(username: String, password: CharArray, argon: Argon2 = BouncyArgon2): PasswordKeys {
        val (code, text) = call("/api/user/${enc(username)}/public", bearer = false)
        if (code != 200) fail("GET user salts", code)
        val salts = json.parseToJsonElement(text).jsonObject
        val loginSalt = SodiumBase64.decode(salts.getValue("passwordSalt").jsonPrimitive.content)
        val keySalt = SodiumBase64.decode(salts.getValue("decryptionKeySalt").jsonPrimitive.content)
        return PasswordKeys(
            username,
            LoginCrypto.derivePasswordHash(password, loginSalt, argon = argon),
            LoginCrypto.deriveDecryptionKey(password, keySalt, argon),
        )
    }

    /** `POST /api/user/login` with the derived keys; solves the sign-in proof of work first unless [captchaDisabled]. */
    fun passwordLogin(keys: PasswordKeys, captchaDisabled: Boolean, twoFactorToken: String? = null): PasswordSignIn {
        val captcha = if (captchaDisabled) null else solveCaptcha()
        val body = buildJsonObject {
            put("username", keys.username)
            put("passwordHash", SodiumBase64.encode(keys.loginHash))
            put("captchaPayload", captcha ?: kotlinx.serialization.json.JsonNull)
            if (twoFactorToken != null) put("twoFactorToken", twoFactorToken)
        }.toString()
        val (code, text) = call("/api/user/login", "POST", body, bearer = false)
        when {
            code == 401 && runCatching { json.parseToJsonElement(text).jsonObject["error"]?.jsonPrimitive?.contentOrNull }.getOrNull() == "two_factor_required" ->
                return PasswordSignIn.TwoFactorRequired
            code == 400 -> return PasswordSignIn.CaptchaRefused
            code == 401 || code == 403 || code == 404 -> return PasswordSignIn.Rejected
            code != 200 -> fail("POST /api/user/login", code)
        }
        val o = json.parseToJsonElement(text).jsonObject
        val token = o["token"]?.jsonPrimitive?.contentOrNull ?: fail("POST /api/user/login (no token)", code)
        val cipher = SodiumBase64.decode(o.getValue("masterKeyCipher").jsonPrimitive.content)
        val nonce = SodiumBase64.decode(o.getValue("masterKeyNonce").jsonPrimitive.content)
        val master = Sodium.secretBoxOpen(cipher, nonce, keys.decryptionKey) ?: throw BackendException("The master key did not open with this password", 0)
        return PasswordSignIn.Success(token, SodiumBase64.encode(master).also { master.fill(0) })
    }

    private fun solveCaptcha(): kotlinx.serialization.json.JsonObject? {
        val (code, text) = call("/api/captcha", bearer = false)
        if (code != 200) fail("GET /api/captcha", code)
        val challenge = json.parseToJsonElement(text).jsonObject
        if (challenge.isEmpty()) return null
        return Altcha.payload(challenge, Altcha.solve(challenge))
    }

    /** The signed-in username, or null when the session is not accepted. */
    fun me(): String? {
        val (code, text) = call("/api/user/me")
        if (code == 401 || code == 403) return null
        if (code != 200) fail("GET /api/user/me", code)
        return json.parseToJsonElement(text).jsonObject["username"]?.jsonPrimitive?.contentOrNull
    }

    /** `GET /api/user/keyValue/<key>`; 404 means the key was never set. */
    fun keyValue(key: String): EncryptedValue? {
        val (code, text) = call("/api/user/keyValue/${enc(key)}")
        if (code == 404) return null
        if (code != 200) fail("GET keyValue/$key", code)
        val o = json.parseToJsonElement(text).jsonObject
        return EncryptedValue(o.getValue("valueCipher").jsonPrimitive.content, o.getValue("valueNonce").jsonPrimitive.content)
    }

    /** `GET /api/user/keyValue`: every stored key in one request; null when the server has no such route (older backends). */
    fun allKeyValues(): Map<String, EncryptedValue>? {
        val (code, text) = call("/api/user/keyValue")
        if (code == 404 || code == 405) return null
        if (code != 200) fail("GET keyValue", code)
        return json.parseToJsonElement(text).jsonArray.mapNotNull { el ->
            val o = el.jsonObject
            val key = o["key"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            key to EncryptedValue(o.getValue("valueCipher").jsonPrimitive.content, o.getValue("valueNonce").jsonPrimitive.content)
        }.toMap()
    }

    /** `POST /api/user/keyValue/<key>`: stores [value] (sealed with the master key) under [key], like the web client. */
    fun setKeyValue(key: String, value: EncryptedValue) {
        val body = buildJsonObject { put("valueCipher", value.cipher); put("valueNonce", value.nonce) }.toString()
        val (code, _) = call("/api/user/keyValue/${enc(key)}", "POST", body)
        if (code !in 200..299) fail("POST keyValue/$key", code)
    }

    /**
     * `POST /api/user/keyValue`: stores [rows] and deletes [remove] in one transaction. False when the server has no
     * such route (older backends), and nothing was written.
     */
    fun replaceKeyValues(rows: Map<String, EncryptedValue>, remove: List<String>): Boolean {
        val body = buildJsonObject {
            put("rows", JsonArray(rows.map { (key, v) -> buildJsonObject { put("key", key); put("valueCipher", v.cipher); put("valueNonce", v.nonce) } }))
            put("remove", JsonArray(remove.map(::JsonPrimitive)))
        }.toString()
        val (code, _) = call("/api/user/keyValue", "POST", body)
        if (code == 404 || code == 405) return false
        if (code !in 200..299) fail("POST keyValue", code)
        return true
    }

    fun deleteKeyValue(key: String) {
        val (code, _) = call("/api/user/keyValue/${enc(key)}", "DELETE")
        if (code !in 200..299 && code != 404) fail("DELETE keyValue/$key", code)
    }

    fun logout() {
        runCatching { call("/api/user/logout", "DELETE") }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}
