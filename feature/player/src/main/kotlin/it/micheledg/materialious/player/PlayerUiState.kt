package it.micheledg.materialious.player

import it.micheledg.materialious.player.captions.CaptionTrackInfo
import it.micheledg.materialious.player.chapters.Chapters
import it.micheledg.materialious.player.playback.PlayerFailure
import it.micheledg.materialious.player.playback.SponsorSegment

enum class Phase { IDLE, LOADING, READY, FAILED }

/** What the screen shows of a playback, besides the position and play state the [androidx.media3.common.Player] gives. */
data class PlayerUiState(
    val videoId: String? = null,
    val phase: Phase = Phase.IDLE,
    val failure: PlayerFailure? = null,
    /** Which load try this is: 1, or 2 and 3 while a bot check or a network failure is being retried. */
    val attempt: Int = 1,
    val title: String? = null,
    /** The channel's name. */
    val author: String? = null,
    val durationMs: Long = 0,
    val isLive: Boolean = false,
    /** True when SABR was not possible and a manifest plays. */
    val manifestPlayback: Boolean = false,
    /** Heights the viewer can pick, tallest first; empty when the format is not selectable. */
    val heights: List<Int> = emptyList(),
    /** The viewer's pick; null is Auto. */
    val selectedHeight: Int? = null,
    /** The height being played. */
    val playingHeight: Int? = null,
    val chapters: Chapters = Chapters(emptyList()),
    val captionTracks: List<CaptionTrackInfo> = emptyList(),
    val captionsOn: Boolean = false,
    val activeCaption: CaptionTrackInfo? = null,
    /** SponsorBlock segments of the wanted categories, drawn on the seek bar; empty when the switch is off. */
    val segments: List<SponsorSegment> = emptyList(),
)
