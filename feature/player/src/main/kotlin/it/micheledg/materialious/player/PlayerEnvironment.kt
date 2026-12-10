package it.micheledg.materialious.player

import it.micheledg.materialious.network.BackendClient
import it.micheledg.materialious.player.captions.CaptionRules
import it.micheledg.materialious.player.chapters.Chapter
import it.micheledg.materialious.player.playback.ManifestKind
import it.micheledg.materialious.player.playback.ReplayedPlayer
import it.micheledg.materialious.sabr.FormatPreferences

/** A stream plain Media3 can play, for when SABR cannot (the Invidious or companion link of the profile). */
data class FallbackStream(
    val url: String,
    val kind: ManifestKind,
    /** True when [url] is on YouTube's side and must go through the backend's `/api/proxy` like everything else. */
    val viaProxy: Boolean = false,
)

/** Looks up a fallback stream for a video; called on a background thread, may block, null when none. */
fun interface FallbackResolver {
    fun resolve(videoId: String): FallbackStream?
}

/**
 * What the player needs from the app, per profile. Built by the app shell when a video opens.
 */
class PlayerEnvironment(
    /** The signed-in backend: `/api/proxy`, `/api/nsig`, `/api/poToken`. */
    val backend: BackendClient,
    /** The profile's `captionRules` keyValue (see [CaptionRules.KEY]). */
    val captionRules: CaptionRules = CaptionRules.DEFAULT,
    val formatPreferences: FormatPreferences = FormatPreferences(
        maxHeight = 720,
        videoCodecPrefixes = listOf("avc1", "vp09"),
        audioCodecPrefixes = listOf("mp4a", "opus"),
    ),
    /** Tallest video format "Auto" may climb to. */
    val autoMaxHeight: Int = 1080,
    /** Chapters from the app's own metadata (Invidious); when null they are read from the description. */
    val chapters: List<Chapter>? = null,
    val fallback: FallbackResolver? = null,
    /** Called about every ten seconds and on pause or stop, for the watch history. */
    val onProgress: ((videoId: String, positionMs: Long, durationMs: Long) -> Unit)? = null,
    /** Debug builds: a saved `/player` answer for a video, so a test run spends no video load. */
    val replay: ((videoId: String) -> ReplayedPlayer?)? = null,
    /** Debug builds: receives the answer of every live load, for [replay]. */
    val saveReplay: ((videoId: String, answer: ReplayedPlayer) -> Unit)? = null,
    /** Debug builds: receives the scrubbed player response and the caption text of a load, to record fixtures. */
    val recordFixture: ((name: String, content: String) -> Unit)? = null,
    val log: (String) -> Unit = {},
)
