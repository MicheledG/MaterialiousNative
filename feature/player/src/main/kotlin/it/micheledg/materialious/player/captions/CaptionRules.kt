package it.micheledg.materialious.player.captions

import it.micheledg.materialious.network.CaptionAction
import it.micheledg.materialious.network.CaptionRuleSpec
import it.micheledg.materialious.network.CaptionRulesDocument

/**
 * Per-profile caption rules, stored as JSON under the keyValue key [KEY] (shared with the web app,
 * documented in docs/NATIVE-ANDROID.md). The first rule whose `videoLanguage` matches the spoken
 * language of the video decides; `*` matches every video.
 */
data class CaptionRule(
    /** Spoken language of the video (`it`, `en`, ...; a region suffix is ignored), or `*`. */
    val videoLanguage: String = "*",
    /** `on` or `off`. */
    val captions: String = "on",
    /** Language of the captions to show. Default English. */
    val language: String = "en",
    /** `uploaded` takes captions somebody wrote before automatic ones; `auto` the other way round. */
    val prefer: String = "uploaded",
    /** Machine-translate another track when none exists in [language]. */
    val translate: Boolean = true,
) {
    fun toSpec(): CaptionRuleSpec = when {
        captions != "on" -> CaptionRuleSpec(videoLanguage, CaptionAction.Off)
        translate -> CaptionRuleSpec(videoLanguage, CaptionAction.Translate, language)
        prefer == "auto" -> CaptionRuleSpec(videoLanguage, CaptionAction.Auto, language)
        else -> CaptionRuleSpec(videoLanguage, CaptionAction.Uploaded, language)
    }
}

data class CaptionRules(
    val version: Int = 1,
    val rules: List<CaptionRule> = DEFAULT_RULES,
) {
    /** The web's stored shape (`{"v":1,"rules":[{match,action,lang}]}`, docs/CAPTIONS.md). */
    fun toJson(): String = CaptionRulesDocument(rules.map { it.toSpec() }).toJson()

    /** The first rule for a video spoken in [videoLanguage] (null when unknown). */
    fun ruleFor(videoLanguage: String?): CaptionRule? {
        val base = videoLanguage?.let(::baseLanguage)
        return rules.firstOrNull { it.videoLanguage == "*" || (base != null && baseLanguage(it.videoLanguage) == base) }
    }

    /** The track to show for a video, or [CaptionChoice.Off]. */
    fun choose(videoLanguage: String?, tracks: List<CaptionTrackInfo>): CaptionChoice {
        val rule = ruleFor(videoLanguage) ?: return CaptionChoice.Off
        if (rule.captions != "on") return CaptionChoice.Off
        return choose(rule, tracks)
    }

    /**
     * The track to offer when the viewer switches captions on although the rule says off: the first
     * rule that is on, or English.
     */
    fun pick(videoLanguage: String?, tracks: List<CaptionTrackInfo>): CaptionChoice {
        val rule = ruleFor(videoLanguage)?.takeIf { it.captions == "on" } ?: rules.firstOrNull { it.captions == "on" } ?: CaptionRule()
        return choose(rule, tracks)
    }

    companion object {
        const val KEY = "captionRules"
        // The web's default: an uploaded English track, no machine translation.
        val DEFAULT_RULES = listOf(
            CaptionRule(videoLanguage = "it", captions = "off"),
            CaptionRule(videoLanguage = "*", captions = "on", language = "en", prefer = "uploaded", translate = false),
        )
        val DEFAULT = CaptionRules()

        /** Tolerant like the web: anything unreadable gives the default rules. */
        fun fromJson(text: String?): CaptionRules =
            CaptionRules(rules = CaptionRulesDocument.fromJson(text).rules.map(::fromSpec))

        private fun fromSpec(s: CaptionRuleSpec) = when (s.action) {
            CaptionAction.Off -> CaptionRule(videoLanguage = s.match, captions = "off")
            CaptionAction.Uploaded -> CaptionRule(s.match, "on", s.lang ?: "en", prefer = "uploaded", translate = false)
            CaptionAction.Auto -> CaptionRule(s.match, "on", s.lang ?: "en", prefer = "auto", translate = false)
            CaptionAction.Translate -> CaptionRule(s.match, "on", s.lang ?: "en", prefer = "uploaded", translate = true)
        }

        fun baseLanguage(code: String): String = code.substringBefore('-').substringBefore('_').lowercase()

        /** The spoken language: the automatic track's language, which is always the speech. */
        fun spokenLanguage(tracks: List<CaptionTrackInfo>, audioTrackId: String? = null): String? =
            tracks.firstOrNull { it.isAuto }?.languageCode?.let(::baseLanguage)
                ?: audioTrackId?.substringBefore('.')?.takeIf { it.length in 2..3 }?.lowercase()

        private fun choose(rule: CaptionRule, tracks: List<CaptionTrackInfo>): CaptionChoice {
            val lang = baseLanguage(rule.language)
            val inLanguage = tracks.filter { baseLanguage(it.languageCode) == lang }
            val uploaded = inLanguage.firstOrNull { !it.isAuto }
            val auto = inLanguage.firstOrNull { it.isAuto }
            val picked = if (rule.prefer == "auto") auto ?: uploaded else uploaded ?: auto
            if (picked != null) return CaptionChoice.Track(picked)
            if (!rule.translate) return CaptionChoice.Off
            val source = tracks.firstOrNull { it.isTranslatable && !it.isAuto } ?: tracks.firstOrNull { it.isTranslatable }
            return source?.let { CaptionChoice.Track(it.copy(translatedTo = lang)) } ?: CaptionChoice.Off
        }
    }
}

sealed interface CaptionChoice {
    data object Off : CaptionChoice
    data class Track(val track: CaptionTrackInfo) : CaptionChoice
}
