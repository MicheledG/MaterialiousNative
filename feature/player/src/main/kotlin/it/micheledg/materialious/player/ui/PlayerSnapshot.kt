package it.micheledg.materialious.player.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import it.micheledg.materialious.player.Phase
import kotlinx.coroutines.delay

/** What the controls read from the player, as one immutable value. */
@Stable
data class PlayerSnapshot(
    val isPlaying: Boolean = false,
    val playWhenReady: Boolean = false,
    val isBuffering: Boolean = false,
    val ended: Boolean = false,
    val positionMs: Long = 0,
    val bufferedMs: Long = 0,
    val durationMs: Long = 0,
    val speed: Float = 1f,
    /** Width over height of the picture as shown, null until the first frame is sized. */
    val videoAspect: Float? = null,
    /** A live watched from well before its edge. */
    val behindLive: Boolean = false,
)

/** While a video loads the player still holds the one before it: its position, length and end are not shown. */
internal fun PlayerSnapshot.during(phase: Phase): PlayerSnapshot =
    if (phase == Phase.LOADING) copy(positionMs = 0, bufferedMs = 0, durationMs = 0, ended = false, behindLive = false) else this

private fun Player.snapshot() = PlayerSnapshot(
    isPlaying = isPlaying,
    playWhenReady = playWhenReady,
    isBuffering = playbackState == Player.STATE_BUFFERING,
    ended = playbackState == Player.STATE_ENDED,
    positionMs = currentPosition.coerceAtLeast(0),
    bufferedMs = bufferedPosition.coerceAtLeast(0),
    durationMs = duration.takeIf { it != C.TIME_UNSET } ?: 0,
    speed = playbackParameters.speed,
    videoAspect = videoSize.takeIf { it.width > 0 && it.height > 0 }?.let { it.width * it.pixelWidthHeightRatio / it.height },
    behindLive = behindLive(),
)

private const val BEHIND_LIVE_MS = 15_000L

/** By the clock when the stream says when its window was; otherwise by the distance to where a live starts. */
private fun Player.behindLive(): Boolean {
    if (!isCommandAvailable(Player.COMMAND_GET_TIMELINE) || currentTimeline.isEmpty || !isCurrentMediaItemLive) return false
    val window = currentTimeline.getWindow(currentMediaItemIndex, Timeline.Window())
    val target = window.liveConfiguration?.targetOffsetMs ?: C.TIME_UNSET
    val offset = currentLiveOffset
    val behind = if (offset != C.TIME_UNSET && target != C.TIME_UNSET) offset - target else window.defaultPositionMs - currentPosition
    return behind > BEHIND_LIVE_MS
}

/** The player's state as Compose state: events update it at once, a ticker keeps the position moving. */
@Composable
fun rememberPlayerSnapshot(player: Player, tickMs: Long = 250): State<PlayerSnapshot> {
    val state = remember(player) { mutableStateOf(player.snapshot()) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                state.value = player.snapshot()
            }
        }
        player.addListener(listener)
        state.value = player.snapshot()
        onDispose { player.removeListener(listener) }
    }
    LaunchedEffect(player) {
        while (true) {
            delay(tickMs)
            val next = player.snapshot()
            if (next != state.value) state.value = next
        }
    }
    return state
}
