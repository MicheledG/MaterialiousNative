package it.micheledg.materialious.network

import java.net.URLEncoder
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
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

    fun deleteKeyValue(key: String) {
        val (code, _) = call("/api/user/keyValue/${enc(key)}", "DELETE")
        if (code !in 200..299 && code != 404) fail("DELETE keyValue/$key", code)
    }

    fun logout() {
        runCatching { call("/api/user/logout", "DELETE") }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}
