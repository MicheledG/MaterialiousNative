package it.micheledg.materialious.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** What the player does on reaching a segment of one SponsorBlock category. */
enum class SponsorChoice(val stored: String?) {
    Off(null),
    /** A "Skip" button while inside the segment. */
    Manual("manual"),
    /** The web's seek bar marking only; this app keeps it as stored and the player does nothing for it. */
    Timeline("timeline"),
    /** Skips and says so, with Undo. */
    Automatic("automatic"),
}

/**
 * The synced `sponsorBlockCategoriesv2` document the web keeps: a JSON object, category to `automatic`, `manual` or `timeline`
 * (a category absent is off), e.g. `{"sponsor":"automatic","selfpromo":"manual","outro":"timeline"}`. `timeline` only marks the
 * web's seek bar; it is not a skip, and this code keeps it untouched when another row changes.
 */
object SponsorBlockCategories {
    /** The categories the settings list, in order. */
    val LISTED: List<String> = listOf("sponsor", "selfpromo", "interaction", "intro", "outro", "preview", "filler", "music_offtopic")

    /** Used while the document was never written, so the switch does something out of the box. */
    val DEFAULTS: Map<String, SponsorChoice> = mapOf(
        "sponsor" to SponsorChoice.Automatic, "selfpromo" to SponsorChoice.Automatic, "interaction" to SponsorChoice.Automatic,
    )

    private fun objectOrNull(json: String?): JsonObject? =
        if (json.isNullOrBlank()) null else runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull()

    /** The choice per category. Null, blank or unreadable text gives [DEFAULTS]; an object emptied on purpose gives none. */
    fun parse(json: String?): Map<String, SponsorChoice> {
        val o = objectOrNull(json) ?: return DEFAULTS
        return o.mapNotNull { (k, v) ->
            when (runCatching { v.jsonPrimitive.contentOrNull }.getOrNull()) {
                "automatic" -> k to SponsorChoice.Automatic
                "manual" -> k to SponsorChoice.Manual
                "timeline" -> k to SponsorChoice.Timeline
                else -> null
            }
        }.toMap()
    }

    /**
     * [json] with [category] set to [choice] and every other entry (`timeline` included, and categories this app does not list)
     * kept in place. From a document never written, the defaults are written out first so the other rows keep their meaning.
     */
    fun with(json: String?, category: String, choice: SponsorChoice): String {
        val base = objectOrNull(json)
            ?: JsonObject(DEFAULTS.mapValues { JsonPrimitive(it.value.stored) })
        val out = LinkedHashMap<String, JsonElement>(base)
        if (choice.stored == null) out.remove(category) else out[category] = JsonPrimitive(choice.stored)
        return JsonObject(out).toString()
    }
}
