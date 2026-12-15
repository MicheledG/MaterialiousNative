package it.micheledg.materialious.app.data

import it.micheledg.materialious.network.CaptionRulesDocument
import it.micheledg.materialious.network.SponsorBlockCategories
import it.micheledg.materialious.network.SponsorChoice
import it.micheledg.materialious.network.SyncedSettings
import it.micheledg.materialious.settings.CaptionBackground
import it.micheledg.materialious.settings.CaptionSize
import it.micheledg.materialious.settings.SettingsState
import it.micheledg.materialious.settings.ThemeMode
import it.micheledg.materialious.settings.speedText
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Between what the account and this device store and what the settings screens show. Synced values are written
 * in the web's text forms (`true`, `1.25`, a JSON object), so a setting changed here reads back on the web.
 */
object SettingsMapping {
    fun state(s: SyncedSettings, l: LocalValues): SettingsState {
        val subtitle = subtitleObject(s.subtitleSettings)
        return SettingsState(
            themeMode = l.themeMode ?: when (s.darkMode) { true -> ThemeMode.Dark; false -> ThemeMode.Light; null -> ThemeMode.System },
            dynamicColor = l.dynamicColor,
            startTab = l.startTab,
            quality = s.defaultQuality,
            autoplayNext = s.autoplayNext,
            speed = s.defaultPlaybackSpeed,
            resume = s.savePlaybackPosition,
            backgroundPlay = l.backgroundPlay,
            pictureInPicture = l.pictureInPicture,
            captionRules = CaptionRulesDocument.fromJson(s.captionRules).rules,
            captionSize = CaptionSize.nearest(subtitle?.get("fontSize")?.jsonPrimitive?.doubleOrNull ?: 3.0),
            captionBackground = CaptionBackground.nearest(subtitle?.get("backgroundOpacity")?.jsonPrimitive?.doubleOrNull ?: 0.75),
            hideShorts = s.hideShorts,
            sponsorBlock = s.sponsorBlock,
            sponsorBlockToast = s.sponsorBlockDisplayToast,
            sponsorChoices = SponsorBlockCategories.parse(s.sponsorBlockCategories),
            deArrow = s.deArrowEnabled,
            deArrowTitlesOnly = s.deArrowTitlesOnly,
        )
    }

    fun local(old: SettingsState, new: SettingsState, current: LocalValues): LocalValues = current.copy(
        // A pick, "system" included, is kept so the account's darkMode stops deciding.
        themeMode = if (new.themeMode != old.themeMode) new.themeMode else current.themeMode,
        dynamicColor = new.dynamicColor,
        startTab = new.startTab,
        backgroundPlay = new.backgroundPlay,
        pictureInPicture = new.pictureInPicture,
    )

    /** The keyValue rows [new] changes against [old], as the text the web stores. */
    fun synced(old: SettingsState, new: SettingsState, current: SyncedSettings): Map<String, String> = buildMap {
        if (new.themeMode != old.themeMode && new.themeMode != ThemeMode.System) put("darkMode", (new.themeMode == ThemeMode.Dark).toString())
        if (new.quality != old.quality) put("defaultQuality", new.quality?.toString() ?: "auto")
        if (new.autoplayNext != old.autoplayNext) put("autoplayNextByDefault", new.autoplayNext.toString())
        if (new.speed != old.speed) put("defaultPlaybackSpeed", speedText(new.speed))
        if (new.resume != old.resume) put("savePlaybackPosition", new.resume.toString())
        if (new.captionRules != old.captionRules) put(CaptionRulesDocument.KEY, CaptionRulesDocument(new.captionRules).toJson())
        if (new.captionSize != old.captionSize || new.captionBackground != old.captionBackground) {
            put("subtitleSettings", subtitleJson(current.subtitleSettings, new.captionSize, new.captionBackground))
        }
        if (new.hideShorts != old.hideShorts) put("hideShorts", new.hideShorts.toString())
        if (new.sponsorBlock != old.sponsorBlock) put("sponsorBlock", new.sponsorBlock.toString())
        if (new.sponsorBlockToast != old.sponsorBlockToast) put("sponsorBlockDisplayToast", new.sponsorBlockToast.toString())
        if (new.sponsorChoices != old.sponsorChoices) {
            // One category at a time onto the stored text, so `timeline` entries and categories this app does not list survive.
            val changed = (new.sponsorChoices.keys + old.sponsorChoices.keys).filter { (new.sponsorChoices[it] ?: SponsorChoice.Off) != (old.sponsorChoices[it] ?: SponsorChoice.Off) }
            put("sponsorBlockCategoriesv2", changed.fold(current.sponsorBlockCategories) { json, c -> SponsorBlockCategories.with(json, c, new.sponsorChoices[c] ?: SponsorChoice.Off) }!!)
        }
        if (new.deArrow != old.deArrow) put("deArrowEnabled", new.deArrow.toString())
        if (new.deArrowTitlesOnly != old.deArrowTitlesOnly) put("deArrowTitlesOnly", new.deArrowTitlesOnly.toString())
    }

    private fun subtitleObject(text: String?): JsonObject? =
        text?.let { runCatching { Json.parseToJsonElement(it).jsonObject }.getOrNull() }

    /** The web's `subtitleSettings` object with the size and background changed and every other field kept. */
    fun subtitleJson(existing: String?, size: CaptionSize, background: CaptionBackground): String {
        val o = subtitleObject(existing)
        val base = linkedMapOf<String, kotlinx.serialization.json.JsonElement>(
            "fontSize" to JsonPrimitive(3), "color" to JsonPrimitive("#ffffff"), "backgroundColor" to JsonPrimitive("rgba(0, 0, 0, 0.8)"),
            "textShadow" to JsonPrimitive("2px 2px 2px rgba(0,0,0,0.8)"), "offset" to JsonPrimitive(0), "fontFamily" to JsonPrimitive("var(--font)"),
            "alignment" to JsonPrimitive("center"), "backgroundOpacity" to JsonPrimitive(0.8),
        )
        o?.forEach { (k, v) -> base[k] = v }
        base["fontSize"] = JsonPrimitive(size.fontSize.let { if (it == it.toInt().toDouble()) it.toInt() as Number else it })
        base["backgroundOpacity"] = JsonPrimitive(background.opacity)
        val color = base["backgroundColor"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val rgba = Regex("""^rgba?\(\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)""").find(color)
        if (rgba != null) base["backgroundColor"] = JsonPrimitive("rgba(${rgba.groupValues[1]}, ${rgba.groupValues[2]}, ${rgba.groupValues[3]}, ${background.opacity})")
        return JsonObject(base).toString()
    }
}
