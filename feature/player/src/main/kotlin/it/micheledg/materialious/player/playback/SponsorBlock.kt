package it.micheledg.materialious.player.playback

import it.micheledg.materialious.network.SponsorBlockCategories
import it.micheledg.materialious.network.SponsorChoice
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/** What the player does when it reaches a segment of a category: skip it, offer to skip it, or nothing. */
enum class SkipMode { AUTOMATIC, MANUAL }

/** One SponsorBlock segment; times in milliseconds. */
data class SponsorSegment(val uuid: String, val category: String, val startMs: Long, val endMs: Long)

/** The profile's SponsorBlock choices: the server, and a [SkipMode] per category (a category absent is left alone). */
data class SponsorBlockPrefs(
    val url: String = "https://sponsor.ajay.app",
    val categories: Map<String, SkipMode> = DEFAULT_CATEGORIES,
    /** Whether a notice (with Undo) is shown when a segment is skipped. */
    val notify: Boolean = false,
) {
    companion object {
        /** Used when the account never chose categories, so the switch does something out of the box. */
        val DEFAULT_CATEGORIES: Map<String, SkipMode> = SponsorBlockCategories.DEFAULTS.mapValues { SkipMode.AUTOMATIC }

        /**
         * The web's `sponsorBlockCategoriesv2`: `{"sponsor":"automatic","intro":"manual","outro":"timeline"}`. `timeline` only
         * marks the seek bar on the web, so it is not a skip here. Null or unreadable text gives the defaults; an
         * object that was emptied on purpose gives no category at all.
         */
        fun categoriesFrom(json: String?): Map<String, SkipMode> =
            SponsorBlockCategories.parse(json).filterValues { it != SponsorChoice.Timeline }
                .mapValues { if (it.value == SponsorChoice.Manual) SkipMode.MANUAL else SkipMode.AUTOMATIC }
    }
}

/** Reads and fetches SponsorBlock answers. */
object SponsorBlockApi {
    /** `GET /api/skipSegments` answer: a list of `{category, actionType, segment: [start, end], UUID}`; only `skip` actions count. */
    fun parse(body: String): List<SponsorSegment> {
        val array = runCatching { Json.parseToJsonElement(body) as? JsonArray }.getOrNull() ?: return emptyList()
        return array.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            if (o["actionType"]?.jsonPrimitive?.contentOrNull.let { it != null && it != "skip" }) return@mapNotNull null
            val times = o["segment"] as? JsonArray ?: return@mapNotNull null
            val start = times.getOrNull(0)?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
            val end = times.getOrNull(1)?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
            val category = o["category"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            if (end <= start) return@mapNotNull null
            SponsorSegment(o["UUID"]?.jsonPrimitive?.contentOrNull ?: "$category-$start", category, (start * 1000).toLong(), (end * 1000).toLong())
        }.sortedBy { it.startMs }
    }

    /** The segments of [videoId] in the wanted categories; empty when there are none (404) or the server cannot be reached. Blocks. */
    fun fetch(http: OkHttpClient, prefs: SponsorBlockPrefs, videoId: String): List<SponsorSegment> {
        if (prefs.categories.isEmpty()) return emptyList()
        val categories = prefs.categories.keys.joinToString(",", "[", "]") { "\"$it\"" }
        val url = runCatching {
            "${prefs.url.trimEnd('/')}/api/skipSegments".toHttpUrl().newBuilder()
                .addQueryParameter("videoID", videoId)
                .addQueryParameter("categories", categories)
                .addQueryParameter("actionTypes", "[\"skip\"]")
                .build()
        }.getOrNull() ?: return emptyList()
        return runCatching {
            http.newCall(Request.Builder().url(url).build()).execute().use { r -> if (r.isSuccessful) parse(r.body.string()) else emptyList() }
        }.getOrDefault(emptyList())
    }
}

/** What reaching a segment asks for. */
sealed interface SkipAction {
    /** Seek to the segment's end. */
    data class Skip(val segment: SponsorSegment) : SkipAction
    /** Tell the viewer a segment is playing and let them skip it. */
    data class Offer(val segment: SponsorSegment) : SkipAction
}

/**
 * Decides, from the playhead, when a segment is skipped or offered. A segment is acted on once per visit: after an
 * Undo, or after the offer was made, it is left alone until the playhead has left it.
 */
class SponsorSkipper(private val segments: List<SponsorSegment>, private val modes: Map<String, SkipMode>) {
    private var handled: String? = null
    /** Segments the viewer took back with Undo: left alone for the rest of the video. */
    private val undone = mutableSetOf<String>()
    private var skipped: SponsorSegment? = null

    /** The segment in manual mode the playhead is inside, for the Skip button; null outside one. */
    fun manualAt(positionMs: Long): SponsorSegment? =
        segments.firstOrNull { modes[it.category] == SkipMode.MANUAL && it.uuid !in undone && positionMs >= it.startMs && positionMs < it.endMs }

    fun check(positionMs: Long): SkipAction? {
        val inside = segments.firstOrNull { modes.containsKey(it.category) && it.uuid !in undone && positionMs >= it.startMs && positionMs < it.endMs }
        if (inside == null) {
            handled = null
            return null
        }
        if (inside.uuid == handled) return null
        handled = inside.uuid
        return when (modes[inside.category]) {
            SkipMode.AUTOMATIC -> {
                skipped = inside
                SkipAction.Skip(inside)
            }
            SkipMode.MANUAL -> SkipAction.Offer(inside)
            null -> null
        }
    }

    /** The viewer took the skip back: where to return to (the segment's start); the segment is not skipped again this visit. */
    fun undo(): Long? = skipped?.let { handled = it.uuid; undone += it.uuid; skipped = null; it.startMs }
}
