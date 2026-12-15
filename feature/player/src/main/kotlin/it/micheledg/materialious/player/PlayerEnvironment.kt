package it.micheledg.materialious.player

import it.micheledg.materialious.network.BackendClient
import it.micheledg.materialious.player.captions.CaptionRules
import it.micheledg.materialious.player.chapters.Chapter
import it.micheledg.materialious.player.playback.ManifestKind
import it.micheledg.materialious.player.playback.ReplayedPlayer
import it.micheledg.materialious.player.playback.SponsorBlockPrefs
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

/** How captions are drawn: [size] is the web's `subtitleSettings.fontSize` (3 is the default), [background] its `backgroundOpacity`. */
data class CaptionStyle(val size: Double = 3.0, val background: Double = 0.75)

/** The profile's playback settings the player honours. */
data class PlayerPrefs(
    /** Speed every video starts at. */
    val speed: Float = 1f,
    /** Play the first related video when this one ends (the app decides which, through [PlayerEnvironment.onEnded]). */
    val autoplayNext: Boolean = false,
    /** False: playback pauses when the app is left (picture in picture excepted). */
    val backgroundPlay: Boolean = true,
    /** False: leaving the app does not shrink the video, and the button is hidden. */
    val pictureInPicture: Boolean = true,
    val captionStyle: CaptionStyle = CaptionStyle(),
    /** Null when SponsorBlock is off. */
    val sponsorBlock: SponsorBlockPrefs? = null,
)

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
    val prefs: PlayerPrefs = PlayerPrefs(),
    /** The video played to its end and [PlayerPrefs.autoplayNext] is on; the app opens what comes next. */
    val onEnded: (() -> Unit)? = null,
    /** What [onEnded] would open, for the card that counts down to it; null (or no answer) leaves the countdown bare. */
    val nextUp: (suspend () -> QueueEntry?)? = null,
    /** True while a playlist has a video after this one: it plays on even with autoplay off. Read when the video ends. */
    val playsOn: () -> Boolean = { false },
    /** The address of a picture for the media notification and lock screen; null leaves it without. */
    val artwork: ((videoId: String) -> String?)? = null,
    /** The sprite sheets of small frames for the seek preview (Invidious storyboards); null leaves the preview without a picture. */
    val storyboards: (suspend (videoId: String) -> List<it.micheledg.materialious.network.Storyboard>)? = null,
    /** Ask the backend for plain stream addresses before opening a SABR session. */
    val plainFirst: Boolean = true,
    /** Debug builds: a local clip for a test video id, played through the real player and session instead of loading; null in release. */
    val debugClip: ((videoId: String) -> androidx.media3.common.MediaItem?)? = null,
    val log: (String) -> Unit = {},
)
