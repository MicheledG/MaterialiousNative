package it.micheledg.materialious.probe

import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

val prettyJson = Json { prettyPrint = true; ignoreUnknownKeys = true }

/** `KEY=VALUE` lines of a 0600 env file, sourced the way `set -a; . file` would (quotes stripped). */
fun readEnvFile(file: File): Map<String, String> {
    if (!file.exists()) return emptyMap()
    return file.readLines().mapNotNull { line ->
        val t = line.trim()
        if (t.isEmpty() || t.startsWith("#") || !t.contains('=')) return@mapNotNull null
        val key = t.removePrefix("export ").substringBefore('=').trim()
        var value = t.substringAfter('=').trim()
        if (value.length >= 2 && (value.first() == '"' && value.last() == '"' || value.first() == '\'' && value.last() == '\'')) {
            value = value.substring(1, value.length - 1)
        }
        key to value
    }.toMap()
}

val materialiousHome: File get() = File(System.getProperty("user.home"), ".materialious")

fun writePrivate(file: File, text: String) {
    file.parentFile.mkdirs()
    if (!file.exists()) {
        Files.createFile(file.toPath(), java.nio.file.attribute.PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
    }
    file.writeText(text)
}

/** The backend session token, kept in a 0600 file so the 1 GiB Argon2 sign-in runs once. */
class SessionStore(private val file: File = File(materialiousHome, "sabr-probe-session.json")) {
    fun load(baseUrl: String): String? {
        if (!file.exists()) return null
        val o = runCatching { Json.parseToJsonElement(file.readText()).jsonObject }.getOrNull() ?: return null
        if (o["baseUrl"]?.jsonPrimitive?.contentOrNull?.trimEnd('/') != baseUrl.trimEnd('/')) return null
        return o["token"]?.jsonPrimitive?.contentOrNull
    }

    fun save(baseUrl: String, token: String) {
        writePrivate(file, buildJsonObject { put("baseUrl", baseUrl.trimEnd('/')); put("token", token) }.toString())
    }
}

/**
 * Keeps the live-load budget: YouTube answered `LOGIN_REQUIRED` after about 50 loads in a day, so
 * the probe refuses a fifth video load within an hour.
 */
class LoadBudget(
    private val file: File = File(materialiousHome, "sabr-probe-loads.log"),
    private val perHour: Int = 4,
) {
    private fun recent(now: Long): List<Long> {
        if (!file.exists()) return emptyList()
        return file.readLines().mapNotNull { it.trim().substringBefore(' ').toLongOrNull() }.filter { now - it < 3_600_000 }
    }

    fun check(now: Long = System.currentTimeMillis()) {
        val n = recent(now).size
        if (n >= perHour) error("Live load budget reached: $n video loads in the last hour (limit $perHour)")
    }

    fun record(label: String, now: Long = System.currentTimeMillis()) {
        file.parentFile.mkdirs()
        file.appendText("$now $label\n")
    }

    fun used(now: Long = System.currentTimeMillis()): Int = recent(now).size
}

/** Removes what must not be committed from a player response: signatures, addresses, visitor ids. */
object Scrub {
    private val urlParams = Regex("([?&](?:sig|lsig|signature|pot|ip|ipbits|key|cpn|visitor|vprv|rm)=)[^&\"]*")
    private val sensitiveKeys = setOf("visitorData", "rolloutToken", "appInstallData", "remoteHost", "deviceExperimentId", "clickTrackingParams", "trackingParams", "ei", "coldConfigData", "coldHashData", "hotHashData")

    /** [secrets] are values known to be private (the visitor id); any string holding one is redacted whole. */
    fun playerResponse(element: JsonElement, secrets: Collection<String> = emptyList()): JsonElement = when (element) {
        is JsonObject -> JsonObject(
            element.mapValues { (k, v) ->
                if (k in sensitiveKeys && v is JsonPrimitive && v.isString) JsonPrimitive("REDACTED") else playerResponse(v, secrets)
            },
        )
        is JsonArray -> JsonArray(element.map { playerResponse(it, secrets) })
        is JsonPrimitive -> when {
            !element.isString -> element
            secrets.any { it.isNotEmpty() && element.content.contains(it) } -> JsonPrimitive("REDACTED")
            element.content.contains("googlevideo.com") || element.content.contains("youtube.com") ->
                JsonPrimitive(urlParams.replace(element.content) { "${it.groupValues[1]}REDACTED" })
            else -> element
        }
    }
}

/** One captured SABR response: every non-media part verbatim, media payloads cut to a few bytes. */
class FixtureRecorder(private val dir: File?, private val keep: Int = 4) {
    private val lines = ArrayList<String>()

    val enabled: Boolean get() = dir != null

    fun recordResponse(rn: Int, status: Int, parts: List<Pair<Int, ByteArray>>, rawBytes: Long) {
        if (dir == null || lines.size >= keep) return
        val arr = JsonArray(
            parts.map { (type, data) ->
                val cut = type == 21 && data.size > 33
                buildJsonObject {
                    put("type", type)
                    put("length", data.size)
                    put("b64", Base64.getEncoder().encodeToString(if (cut) data.copyOf(33) else data))
                    if (cut) put("truncated", true)
                }
            },
        )
        lines += buildJsonObject {
            put("requestNumber", rn)
            put("httpStatus", status)
            put("rawBytes", rawBytes)
            put("parts", arr)
        }.toString()
    }

    fun flush(name: String) {
        if (dir == null || lines.isEmpty()) return
        dir.mkdirs()
        File(dir, name).writeText(lines.joinToString("\n", postfix = "\n"))
    }
}
