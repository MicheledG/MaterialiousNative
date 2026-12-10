package it.micheledg.materialious.network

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

/** What a caption rule does; the names are the web's `action` values. */
enum class CaptionAction(val wire: String) {
    Off("off"), Uploaded("uploaded"), Auto("auto"), Translate("translate");

    companion object {
        fun of(wire: String?): CaptionAction? = entries.firstOrNull { it.wire == wire }
    }
}

/** One rule of the web's `captionRules` keyValue: `match` is the spoken language or `*`; [lang] is unused by `off`. */
data class CaptionRuleSpec(val match: String, val action: CaptionAction, val lang: String? = null)

/**
 * The `captionRules` keyValue exactly as the web stores it (docs/CAPTIONS.md): `{"v":1,"rules":[...]}`.
 * Reading is as tolerant as the web's `normalizeCaptionRules`: unusable rules are dropped and anything
 * unreadable gives the default.
 */
data class CaptionRulesDocument(val rules: List<CaptionRuleSpec>) {
    fun toJson(): String = buildJsonObject {
        put("v", 1)
        put("rules", JsonArray(rules.map { r ->
            buildJsonObject {
                put("match", r.match)
                put("action", r.action.wire)
                if (r.action != CaptionAction.Off && r.lang != null) put("lang", r.lang)
            }
        }))
    }.toString()

    companion object {
        const val KEY = "captionRules"
        const val MAX_RULES = 32
        val DEFAULT = CaptionRulesDocument(
            listOf(
                CaptionRuleSpec("it", CaptionAction.Off),
                CaptionRuleSpec("*", CaptionAction.Uploaded, "en"),
            ),
        )

        /** `en-US`, `a.en` and `EN` all become `en`. */
        fun languageOf(code: String): String = code.trim().lowercase().removePrefix("a.").split('-', '_')[0]

        fun fromJson(text: String?): CaptionRulesDocument {
            if (text.isNullOrBlank()) return DEFAULT
            val list = runCatching { Json.parseToJsonElement(text).jsonObject["rules"] as? JsonArray }.getOrNull() ?: return DEFAULT
            val rules = list.mapNotNull { rule(it) }.take(MAX_RULES)
            return CaptionRulesDocument(rules)
        }

        private fun rule(element: JsonElement): CaptionRuleSpec? {
            val o = element as? JsonObject ?: return null
            val match = (o["match"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
            val action = CaptionAction.of((o["action"] as? JsonPrimitive)?.contentOrNull) ?: return null
            val m = if (match == "*") "*" else languageOf(match)
            if (action == CaptionAction.Off) return CaptionRuleSpec(m, action)
            val lang = (o["lang"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() } ?: return null
            return CaptionRuleSpec(m, action, languageOf(lang))
        }
    }
}
