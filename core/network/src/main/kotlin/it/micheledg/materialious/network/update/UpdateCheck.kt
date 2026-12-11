package it.micheledg.materialious.network.update

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * Which release is the newest, from the project's GitHub releases. The app is tagged `android-vX.Y.Z`;
 * drafts, prereleases and other tags are ignored. Pure: [UpdateClient] fetches the JSON.
 */
object UpdateCheck {
    const val LATEST_API = "https://api.github.com/repos/MicheledG/MaterialiousNative/releases/latest"
    const val RELEASES_PAGE = "https://github.com/MicheledG/MaterialiousNative/releases"
    const val TAG_PREFIX = "android-v"

    /** The automatic check runs at most this often, when the app is opened. */
    const val MIN_INTERVAL_MS = 24 * 60 * 60 * 1000L

    /** Only a download from this project's own releases is offered; anything else falls back to the release page. */
    private const val DOWNLOAD_PREFIX = "https://github.com/MicheledG/MaterialiousNative/releases/download/"
    private const val PAGE_PREFIX = "https://github.com/MicheledG/MaterialiousNative/releases/"

    /** The newest release: its version, the APK to download (or the release page when no APK is attached) and the notes. */
    data class Latest(val version: String, val downloadUrl: String, val pageUrl: String, val notes: String)

    private val json = Json { ignoreUnknownKeys = true }

    /** The release in a `releases/latest` answer, or null when it is not a usable app release. */
    fun parse(text: String): Latest? {
        val o = (runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject) ?: return null
        if (o.bool("draft") || o.bool("prerelease")) return null
        val tag = o.str("tag_name") ?: return null
        val version = version(tag) ?: return null
        val page = o.str("html_url")?.takeIf { it.startsWith(PAGE_PREFIX) } ?: "$RELEASES_PAGE/tag/$tag"
        val assets = (o["assets"] as? JsonArray)?.map { it.jsonObject } ?: emptyList()
        val apk = assets.mapNotNull { it.str("browser_download_url") }
            .firstOrNull { it.startsWith(DOWNLOAD_PREFIX) && it.endsWith(".apk") }
        return Latest(version, apk ?: page, page, shortNotes(o.str("body").orEmpty()))
    }

    /** The version in a release tag ("android-v0.6.1" gives "0.6.1"), or null. */
    fun version(tag: String): String? {
        if (!tag.startsWith(TAG_PREFIX)) return null
        val version = tag.removePrefix(TAG_PREFIX)
        return version.takeIf { components(it) != null }
    }

    /** Whether [candidate] is newer than [current], numerically per component. */
    fun isNewer(candidate: String, current: String): Boolean {
        val x = components(candidate) ?: return false
        val y = components(current) ?: return false
        for (i in 0 until maxOf(x.size, y.size)) {
            val c = (x.getOrNull(i) ?: 0).compareTo(y.getOrNull(i) ?: 0)
            if (c != 0) return c > 0
        }
        return false
    }

    /** Whether the automatic check is due: never checked, [MIN_INTERVAL_MS] passed, or the clock went back. */
    fun isDue(nowMs: Long, lastCheckMs: Long?): Boolean =
        lastCheckMs == null || nowMs - lastCheckMs >= MIN_INTERVAL_MS || nowMs < lastCheckMs

    /** The first lines of the release notes as plain text, without Markdown markers. */
    fun shortNotes(body: String, max: Int = 160): String {
        val text = body.lineSequence()
            .map { it.trim().trimStart('#', '-', '*', '>', ' ').replace("`", "").replace("**", "").trim() }
            .filter { it.isNotEmpty() }
            .take(3)
            .joinToString(" ")
        return if (text.length <= max) text else text.take(max - 1).trimEnd() + "…"
    }

    private fun components(version: String): List<Int>? {
        val parts = version.split(".").map { it.toIntOrNull() }
        return if (parts.isEmpty() || parts.any { it == null || it < 0 }) null else parts.map { it!! }
    }

    private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.bool(key: String) = (this[key] as? JsonPrimitive)?.booleanOrNull ?: false
}
