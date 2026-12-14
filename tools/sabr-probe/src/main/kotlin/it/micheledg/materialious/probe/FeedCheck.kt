package it.micheledg.materialious.probe

import it.micheledg.materialious.feed.Profiles
import it.micheledg.materialious.feed.ProfileWire
import it.micheledg.materialious.network.AccountClient
import it.micheledg.materialious.network.PasswordSignIn
import it.micheledg.materialious.network.SodiumBase64
import it.micheledg.materialious.network.SyncedSettings
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Reads the stored recommendation profile of the e2e account and prints aggregates only: row counts, chunk count,
 * size, channel and topic counts and the rows' timestamps. No value, title or channel id is ever printed.
 */
object FeedCheck {
    fun run() {
        val e = readEnvFile(File(materialiousHome, "e2e.env"))
        val url = e["MATERIALIOUS_E2E_URL"] ?: error("MATERIALIOUS_E2E_URL is missing")
        val user = e["MATERIALIOUS_E2E_USER"] ?: error("MATERIALIOUS_E2E_USER is missing")
        val pass = e["MATERIALIOUS_E2E_PASSWORD"] ?: error("MATERIALIOUS_E2E_PASSWORD is missing")
        val account = AccountClient(url)
        val config = account.config()
        val keys = account.deriveKeys(user, pass.toCharArray())
        val ok = account.passwordLogin(keys, config.captchaDisabled) as? PasswordSignIn.Success ?: error("sign-in was not accepted")
        keys.wipe()
        val master = SodiumBase64.decode(ok.masterKey)
        val raw = HttpClient.newHttpClient().send(
            HttpRequest.newBuilder(URI.create(url.trimEnd('/') + "/api/user/keyValue")).header("Authorization", "Bearer ${ok.token}").GET().build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        println("GET keyValue: ${raw.statusCode()}")
        val rows = Json.parseToJsonElement(raw.body()).jsonArray
        println("rows total: ${rows.size}")
        val fields = rows.firstOrNull()?.jsonObject?.keys
        println("row fields: $fields")
        val feedRows = rows.map { it.jsonObject }.filter { it["key"]?.jsonPrimitive?.content?.startsWith("feedProfile") == true }
        println("feedProfile rows: ${feedRows.size}")
        for (f in fields.orEmpty().filter { Regex("(?i)(at|date|time|updated|created)").containsMatchIn(it) }) {
            val v = feedRows.mapNotNull { it[f]?.jsonPrimitive?.content }
            if (v.isNotEmpty()) println("  $f: min ${v.min()} max ${v.max()} distinct ${v.toSet().size}")
        }
        val byKey = feedRows.associateBy { it["key"]!!.jsonPrimitive.content }
        fun plain(key: String): String? = byKey[key]?.let {
            SyncedSettings.decrypt(it.cipherValue(), master)
        }
        println("feedProfile.n present: ${byKey.containsKey("feedProfile.n")}")
        val n = plain("feedProfile.n")
        println("feedProfile.n decrypts: ${n != null}; value: ${n?.trim()}")
        val count = ProfileWire.count(n)
        println("chunk count read: $count")
        if (count == null) return
        val decrypted = (0 until count).count { plain("feedProfile.$it") != null }
        val present = (0 until count).count { byKey.containsKey("feedProfile.$it") }
        println("chunks present $present of $count, decrypting $decrypted")
        val extra = byKey.keys.filter { it.startsWith("feedProfile.") && it != "feedProfile.n" }.mapNotNull { it.removePrefix("feedProfile.").toIntOrNull() }.filter { it >= count }
        println("chunk rows beyond n: ${extra.size}")
        val json = ProfileWire.assemble(count) { plain("feedProfile.$it") } ?: run { println("assemble: a chunk is missing"); return }
        println("profile size: ${json.length} chars")
        val tree = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrElse { println("JSON parse failed: ${it.javaClass.simpleName}"); return }
        println("top-level keys: ${tree.keys}; v=${tree["v"]}")
        val channels = tree["channels"] as? JsonObject
        val topics = tree["topics"] as? JsonObject
        println("raw channels: ${channels?.size}, topics: ${topics?.size}")
        val sizes = channels?.values?.flatMap { it.jsonObject.values }?.map { (it as? JsonArray)?.size ?: -1 }?.groupingBy { it }?.eachCount()
        println("channel entry array sizes: $sizes")
        val devices = channels?.values?.flatMap { it.jsonObject.keys }?.groupingBy { it }?.eachCount()
        println("channel entries per device id: ${devices?.size} devices, sizes ${devices?.values?.sorted()}")
        val p = Profiles.parse(json)
        println("Kotlin parse: channels ${p.channels.size}, topics ${p.topics.size}")
    }

    private fun JsonObject.cipherValue() = it.micheledg.materialious.network.EncryptedValue(
        getValue("valueCipher").jsonPrimitive.content, getValue("valueNonce").jsonPrimitive.content,
    )
}
