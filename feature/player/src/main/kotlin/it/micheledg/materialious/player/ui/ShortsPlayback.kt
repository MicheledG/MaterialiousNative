package it.micheledg.materialious.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import it.micheledg.materialious.player.Phase
import it.micheledg.materialious.player.playback.PlayerFailure
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import it.micheledg.materialious.player.PlaybackController
import it.micheledg.materialious.player.PlayerEnvironment
import it.micheledg.materialious.player.R

/**
 * Held for as long as Shorts is on screen: the shared player loops the video it has, and it stops when Shorts goes
 * away. The pages come and go as the viewer swipes, so this lives above them.
 */
@Composable
fun ShortsSession(muted: Boolean = false) {
    val controller = PlaybackController.get(LocalContext.current)
    val page = remember { intArrayOf(0) }
    DisposableEffect(controller) {
        page[0] = controller.enterShorts()
        onDispose { controller.leaveShorts(page[0]) }
    }
    // A Short loops with nothing to end it: leaving the app pauses it, whatever background play says.
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val activity = androidx.activity.compose.LocalActivity.current
    DisposableEffect(owner, controller, activity) {
        var playing = false
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP && activity?.isChangingConfigurations != true) {
                playing = controller.player.playWhenReady
                // A load that ends while the app is away waits too.
                controller.holdShort(true, page[0])
            }
            if (event == androidx.lifecycle.Lifecycle.Event.ON_START) {
                controller.holdShort(false, page[0])
                if (playing) controller.player.play()
                playing = false
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    // The picture reaches under the status bar, whatever the theme.
    DarkStatusBar(activity, true)
    // Mute is the player's volume, so it holds from one Short to the next and is given back when Shorts is left.
    LaunchedEffect(controller, muted) { controller.player.volume = if (muted) 0f else 1f }
}

/** How far a Short has played, as a line along the foot of the picture. */
@Composable
fun ShortProgressLine(progress: Float, modifier: Modifier = Modifier) {
    LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = modifier.fillMaxWidth(), drawStopIndicator = {})
}

/** A tall Short fills the page, losing a little at the sides; a square or wide one is shown whole. Neither is stretched. */
internal fun shortFrame(videoAspect: Float?): FrameMode = if (videoAspect != null && videoAspect <= TALL_ASPECT) FrameMode.FILL else FrameMode.FIT

/** Between 9:16 (0.56) and 4:5 (0.8), which would lose a third of its width. */
private const val TALL_ASPECT = 0.65f

/** One Short on the shared player: it loads [videoId] when composed, a tap pauses and resumes. */
@Composable
fun ShortPlayer(environment: PlayerEnvironment, videoId: String, modifier: Modifier = Modifier) {
    val controller = PlaybackController.get(LocalContext.current)
    LaunchedEffect(videoId) { controller.playShort(environment, videoId) }
    val snapshot by rememberPlayerSnapshot(controller.player)
    val state by controller.state.collectAsState()
    // Until the controller takes this video on, its state is still the last one's.
    val phase = if (state.videoId == videoId) state.phase else Phase.LOADING
    Box(
        modifier.stillTap { if (controller.player.playWhenReady) controller.pause() else controller.player.play() },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.matchParentSize().background(Color.Black).clipToBounds(), contentAlignment = Alignment.Center) {
            VideoFrame(snapshot.videoAspect, shortFrame(snapshot.videoAspect), Modifier.fillMaxSize()) {
                PlayerSurface(player = controller.player, surfaceType = SURFACE_TYPE_SURFACE_VIEW, modifier = Modifier.fillMaxSize())
            }
        }
        // The shape is known a moment after the first frame: covered until then, or it would flash stretched.
        SurfaceCover(phase == Phase.LOADING || snapshot.videoAspect == null, Modifier.matchParentSize())
        ShortStatus(phase, state.failure, snapshot.isBuffering, controller::retry)
        if (phase == Phase.READY && !snapshot.playWhenReady) Icon(Icons.Filled.PlayArrow, contentDescription = stringResource(R.string.play), tint = Color.White, modifier = Modifier.size(72.dp))
        if (phase == Phase.READY && snapshot.durationMs > 0) ShortProgressLine(snapshot.positionMs.toFloat() / snapshot.durationMs, Modifier.align(Alignment.BottomCenter))
    }
}

/** Black over the picture: the surface must not show what was there before. */
@Composable
internal fun SurfaceCover(covered: Boolean, modifier: Modifier = Modifier) {
    if (covered) Box(modifier.background(Color.Black).testTag("surface-cover"))
}

/** A spinner while a Short loads or buffers, and the reason with "Try again" when it will not play. */
@Composable
internal fun ShortStatus(phase: Phase, failure: PlayerFailure?, buffering: Boolean, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    when {
        phase == Phase.FAILED -> ErrorPanel(failure, onRetry, modifier)
        phase == Phase.LOADING || (phase == Phase.READY && buffering) -> {
            val loading = stringResource(R.string.loading)
            CircularProgressIndicator(modifier.semantics { contentDescription = loading }, color = Color.White)
        }
    }
}

/** A tap of a finger that stays put. A click would also take the swipe that finds no other Short to go to. */
@Composable
internal fun Modifier.stillTap(onTap: () -> Unit): Modifier {
    val tap by rememberUpdatedState(onTap)
    return semantics { onClick { tap(); true } }.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            var still = true
            do {
                val event = awaitPointerEvent()
                if (event.changes.any { it.isConsumed || (it.position - down.position).getDistance() > viewConfiguration.touchSlop }) still = false
            } while (event.changes.any { it.pressed })
            if (still) tap()
        }
    }
}
