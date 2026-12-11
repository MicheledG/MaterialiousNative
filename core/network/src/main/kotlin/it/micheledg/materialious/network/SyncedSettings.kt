package it.micheledg.materialious.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The account's Invidious link: the `authToken` setting, `{username, token, instance}`. */
data class InvidiousLink(val username: String, val token: String, val instance: String?)

/** The synced settings the native app reads in M1 (keys are those of `persistedStoreKeys`). */
data class SyncedSettings(
    val invidiousLink: InvidiousLink? = null,
    val invidiousInstance: String? = null,
    val darkMode: Boolean? = null,
    val hideShorts: Boolean = false,
    val region: String? = null,
    val displayThumbnailAvatars: Boolean = true,
    /** The `defaultQuality` key: a height such as 1080, null for "auto" or unset. */
    val defaultQuality: Int? = null,
    /** The `captionRules` key as stored (JSON text); null when never set. */
    val captionRules: String? = null,
    /** The `watchHistoryEnabled` key; on unless set to false, like the web default. */
    val watchHistoryEnabled: Boolean = true,
    /** `autoplayNextByDefault`: off unless set. */
    val autoplayNext: Boolean = false,
    /** `defaultPlaybackSpeed`, 1 unless set. */
    val defaultPlaybackSpeed: Float = 1f,
    /** `savePlaybackPosition`: on unless set, like the web default. */
    val savePlaybackPosition: Boolean = true,
    val sponsorBlock: Boolean = true,
    val sponsorBlockDisplayToast: Boolean = false,
    val deArrowEnabled: Boolean = false,
    val deArrowTitlesOnly: Boolean = true,
    /** The `subtitleSettings` key as stored (JSON text); null when never set. */
    val subtitleSettings: String? = null,
) {
    /** The Invidious origin feed calls go to: the link's own, else the configured instance. */
    val feedInstance: String? get() = (invidiousLink?.instance?.takeIf { it.isNotBlank() } ?: invidiousInstance?.takeIf { it.isNotBlank() })?.trimEnd('/')

    companion object {
        val KEYS = listOf("authToken", "invidiousInstance", "darkMode", "hideShorts", "region", "displayThumbnailAvatars", "defaultQuality", "captionRules", "watchHistoryEnabled",
            "autoplayNextByDefault", "defaultPlaybackSpeed", "savePlaybackPosition", "sponsorBlock", "sponsorBlockDisplayToast",
            "deArrowEnabled", "deArrowTitlesOnly", "subtitleSettings",
        )

        /** [raw] holds each key's decrypted text, absent when the key was never set (a 404). */
        fun fromRaw(raw: Map<String, String?>): SyncedSettings {
            fun bool(k: String): Boolean? = raw[k]?.trim()?.lowercase()?.let { if (it == "true") true else if (it == "false") false else null }
            return SyncedSettings(
                invidiousLink = raw["authToken"]?.let(::parseLink),
                invidiousInstance = raw["invidiousInstance"]?.takeIf { it.isNotBlank() },
                darkMode = bool("darkMode"),
                hideShorts = bool("hideShorts") ?: false,
                region = raw["region"]?.takeIf { it.isNotBlank() },
                displayThumbnailAvatars = bool("displayThumbnailAvatars") ?: true,
                defaultQuality = raw["defaultQuality"]?.trim()?.trim('"')?.removeSuffix("p")?.toIntOrNull(),
                captionRules = raw["captionRules"]?.takeIf { it.isNotBlank() },
                watchHistoryEnabled = bool("watchHistoryEnabled") ?: true,
                autoplayNext = bool("autoplayNextByDefault") ?: false,
                defaultPlaybackSpeed = raw["defaultPlaybackSpeed"]?.trim()?.toFloatOrNull()?.takeIf { it in 0.25f..4f } ?: 1f,
                savePlaybackPosition = bool("savePlaybackPosition") ?: true,
                sponsorBlock = bool("sponsorBlock") ?: true,
                sponsorBlockDisplayToast = bool("sponsorBlockDisplayToast") ?: false,
                deArrowEnabled = bool("deArrowEnabled") ?: false,
                deArrowTitlesOnly = bool("deArrowTitlesOnly") ?: true,
                subtitleSettings = raw["subtitleSettings"]?.takeIf { it.isNotBlank() },
            )
        }

        fun parseLink(text: String): InvidiousLink? = runCatching {
            val o = Json.parseToJsonElement(text).jsonObject
            val token = o["token"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() } ?: return null
            InvidiousLink(o["username"]?.jsonPrimitive?.contentOrNull ?: "", token, o["instance"]?.jsonPrimitive?.contentOrNull)
        }.getOrNull()

        fun encrypt(text: String, masterKey: ByteArray): EncryptedValue {
            val nonce = Sodium.randomBytes(24)
            return EncryptedValue(SodiumBase64.encode(Sodium.secretBox(text.toByteArray(Charsets.UTF_8), nonce, masterKey)), SodiumBase64.encode(nonce))
        }

        fun decrypt(value: EncryptedValue, masterKey: ByteArray): String? =
            Sodium.secretBoxOpen(SodiumBase64.decode(value.cipher), SodiumBase64.decode(value.nonce), masterKey)?.toString(Charsets.UTF_8)
    }
}
