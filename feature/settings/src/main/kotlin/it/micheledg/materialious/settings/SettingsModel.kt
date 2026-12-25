package it.micheledg.materialious.settings

import it.micheledg.materialious.network.CaptionRuleSpec
import it.micheledg.materialious.network.CaptionRulesDocument
import it.micheledg.materialious.network.SponsorBlockCategories
import it.micheledg.materialious.network.SponsorChoice

enum class ThemeMode { System, Light, Dark }

/** The tab the app opens on. */
/** The tab the app opens on; `Home` is the feed, `Channels` the subscribed channels. */
enum class StartTab { Home, Channels, You }

/** Caption text size: [fontSize] is the web's `subtitleSettings.fontSize` (a percentage of the video height). */
enum class CaptionSize(val fontSize: Double) {
    Small(2.0), Medium(3.0), Large(4.5), ExtraLarge(6.0);

    companion object {
        /** The step nearest to a stored size, so a value another client wrote still lands on a choice. */
        fun nearest(fontSize: Double): CaptionSize = entries.minBy { kotlin.math.abs(it.fontSize - fontSize) }
    }
}

/** How opaque the box behind captions is: the web's `subtitleSettings.backgroundOpacity`. */
enum class CaptionBackground(val opacity: Double) {
    None(0.0), Light(0.4), Medium(0.75), Solid(1.0);

    companion object {
        fun nearest(opacity: Double): CaptionBackground = entries.minBy { kotlin.math.abs(it.opacity - opacity) }
    }
}

/** Playback speeds the default can take. */
val SPEED_CHOICES = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

/** Heights the default quality can take; null is Auto. */
val QUALITY_CHOICES: List<Int?> = listOf(null, 144, 240, 360, 480, 720, 1080, 1440, 2160)

/**
 * Everything the settings screens show and change for the profile in use. Values the web also keeps
 * (quality, autoplay, speed, resume, caption rules and background, SponsorBlock, DeArrow, dark mode) sync
 * through the account; the rest stays on this device.
 */
data class SettingsState(
    // Appearance (this device)
    val themeMode: ThemeMode = ThemeMode.System,
    val dynamicColor: Boolean = true,
    val startTab: StartTab = StartTab.Home,
    // Playback
    val quality: Int? = null,
    val autoplayNext: Boolean = false,
    val speed: Float = 1f,
    val resume: Boolean = true,
    /** This device only: keep playing when the app is left. */
    val backgroundPlay: Boolean = true,
    /** This device only: shrink to picture in picture when the app is left. */
    val pictureInPicture: Boolean = true,
    // Captions
    val captionRules: List<CaptionRuleSpec> = CaptionRulesDocument.DEFAULT.rules,
    /** This device only: a size that suits a television is far too large on a phone. */
    val captionSize: CaptionSize = CaptionSize.Medium,
    val captionBackground: CaptionBackground = CaptionBackground.Medium,
    // Content
    /** Synced `hideShorts`: keeps Shorts out of the feeds. */
    val hideShorts: Boolean = false,
    val sponsorBlock: Boolean = true,
    val sponsorBlockToast: Boolean = false,
    /** Synced `sponsorBlockCategoriesv2`: what the player does per category; one not in the map is off. */
    val sponsorChoices: Map<String, SponsorChoice> = SponsorBlockCategories.DEFAULTS,
    val deArrow: Boolean = false,
    val deArrowTitlesOnly: Boolean = true,
)

/** The Content page's link to what the viewer hid from Home: how many channels, and the way to bring them back. */
data class ContentActions(
    val hiddenChannels: Int = 0,
    val onResetHiddenChannels: () -> Unit = {},
)

/** A profile as the account page lists it; the app draws its avatar. */
data class ProfileRow(val id: String, val label: String, val username: String, val hasPin: Boolean, val initial: String)

/** What the account page does; the screens never reach into the registry. */
class AccountActions(
    val onSwitch: (String) -> Unit = {},
    val onAdd: () -> Unit = {},
    val onSignOut: () -> Unit = {},
    val onSetPin: (String) -> Unit = {},
    val onClearPin: () -> Unit = {},
    /** Ends every session of the account but this one; the number ended, or null when the server could not be reached or refused. */
    val onSignOutOthers: suspend () -> Int? = { null },
)

/** What the About page shows. None of it is secret. */
data class AboutInfo(
    val versionName: String,
    val versionCode: Int,
    val debug: Boolean,
    val androidRelease: String,
    val sdk: Int,
    val device: String,
    val locale: String,
    val fontScale: Float,
    val serverHost: String,
    val serverVersion: String?,
    val syncedKeys: List<String>,
    /** The stack trace of the last crash on this device (no user data), or null. */
    val lastCrash: String? = null,
)

object Diagnostics {
    /** Plain text for a bug report: versions, device and which settings differ from the defaults; never a token, key, username or address. */
    fun text(about: AboutInfo, state: SettingsState): String = buildString {
        appendLine("Materialious native ${about.versionName} (${about.versionCode})${if (about.debug) " debug" else ""}")
        appendLine("Android ${about.androidRelease} (SDK ${about.sdk}), ${about.device}")
        appendLine("Locale ${about.locale}, font scale ${about.fontScale}")
        appendLine("Server ${about.serverHost}${about.serverVersion?.let { " $it" }.orEmpty()}")
        appendLine("Synced keys ${about.syncedKeys.sorted().joinToString(",")}")
        val d = SettingsState()
        val changed = buildList {
            if (state.themeMode != d.themeMode) add("theme=${state.themeMode}")
            if (state.dynamicColor != d.dynamicColor) add("dynamicColor=${state.dynamicColor}")
            if (state.quality != d.quality) add("quality=${state.quality ?: "auto"}")
            if (state.autoplayNext != d.autoplayNext) add("autoplayNext=${state.autoplayNext}")
            if (state.speed != d.speed) add("speed=${state.speed}")
            if (state.resume != d.resume) add("resume=${state.resume}")
            if (state.backgroundPlay != d.backgroundPlay) add("backgroundPlay=${state.backgroundPlay}")
            if (state.pictureInPicture != d.pictureInPicture) add("pip=${state.pictureInPicture}")
            if (state.captionRules != d.captionRules) add("captionRules=${state.captionRules.size}")
            if (state.hideShorts != d.hideShorts) add("hideShorts=${state.hideShorts}")
            if (state.sponsorBlock != d.sponsorBlock) add("sponsorBlock=${state.sponsorBlock}")
            if (state.deArrow != d.deArrow) add("deArrow=${state.deArrow}")
        }
        append("Settings changed: ${changed.ifEmpty { listOf("none") }.joinToString(", ")}")
        about.lastCrash?.takeIf { it.isNotBlank() }?.let { append("\nLast crash:\n").append(it.trim()) }
    }
}

/** The open-source projects the app is built from. */
val LICENCES: List<Pair<String, String>> = listOf(
    "Materialious" to "AGPL-3.0",
    "googlevideo and YouTube.js (SABR client logic, ported)" to "MIT",
    "Kotlin and kotlinx (coroutines, serialization)" to "Apache-2.0",
    "AndroidX (Compose, Material 3, Navigation 3, Room, DataStore, Paging, Media3)" to "Apache-2.0",
    "OkHttp and Okio" to "Apache-2.0",
    "Coil" to "Apache-2.0",
    "Guava, JSpecify, Accompanist" to "Apache-2.0",
    "Bouncy Castle" to "MIT",
    "Lazysodium" to "MPL-2.0",
    "JNA" to "Apache-2.0 / LGPL-2.1",
    "libsodium" to "ISC",
)

/** A group of channels the viewer filters Home by. */
data class FeedGroup(val id: String, val name: String, val channelIds: List<String>)

/** A subscribed channel the group editor can pick. */
data class ChannelChoice(val id: String, val name: String)

/** What a Takeout import found, for the line under the import row. */
data class TakeoutResult(val videos: Int, val channels: Int, val subscriptions: Int)

/** The Home feed page: what the viewer chose and the last import. */
data class HomeFeedState(
    /** 0 (what I already watch) to 100 (new things). */
    val discovery: Int = 30,
    val follow: List<String> = emptyList(),
    val block: List<String> = emptyList(),
    val groups: List<FeedGroup> = emptyList(),
    /** Every channel followed, for the group editor; null until they are read. */
    val channels: List<ChannelChoice>? = emptyList(),
    val channelsFailed: Boolean = false,
    val importing: Boolean = false,
    val imported: TakeoutResult? = null,
    val importFailed: Boolean = false,
)

/** What the Home feed page does; the screens never reach into the engine. */
class HomeFeedActions(
    val onDiscovery: (Int) -> Unit = {},
    val onAddTopic: (block: Boolean, phrase: String) -> Unit = { _, _ -> },
    val onRemoveTopic: (block: Boolean, phrase: String) -> Unit = { _, _ -> },
    /** [id] null creates a group. */
    val onSaveGroup: (id: String?, name: String, channelIds: List<String>) -> Unit = { _, _, _ -> },
    val onDeleteGroup: (id: String) -> Unit = {},
    /** The files picked: one Takeout zip, or the individual exports. */
    val onImport: (List<android.net.Uri>) -> Unit = {},
    val onReset: () -> Unit = {},
    val onRetryChannels: () -> Unit = {},
)
