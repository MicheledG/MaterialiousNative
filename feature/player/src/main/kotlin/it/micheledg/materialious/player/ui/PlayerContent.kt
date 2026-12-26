package it.micheledg.materialious.player.ui

import androidx.compose.foundation.background
import it.micheledg.materialious.player.EndSuggestions
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import it.micheledg.materialious.player.R
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Card
import androidx.compose.ui.platform.testTag
import it.micheledg.materialious.player.QueueEntry
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import it.micheledg.materialious.player.PlayerQueue
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.ClosedCaptionOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import it.micheledg.materialious.player.playback.FrameSource
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.Density
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import it.micheledg.materialious.player.QueueRepeat
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.state.rememberPresentationState
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import it.micheledg.materialious.player.Phase
import it.micheledg.materialious.player.PlayerUiState
import it.micheledg.materialious.player.CaptionStyle
import it.micheledg.materialious.player.captions.CaptionTimeline
import it.micheledg.materialious.player.captions.CaptionTrackInfo
import it.micheledg.materialious.player.playback.PlayerFailure
import it.micheledg.materialious.player.playback.Sleep
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the controls can ask of the host beyond what the [Player] does itself. */
class PlayerActions(
    val onQuality: (Int?) -> Unit = {},
    val onCaptionsOn: (Boolean) -> Unit = {},
    val onCaptionTrack: (CaptionTrackInfo) -> Unit = {},
    val onFullscreen: (() -> Unit)? = null,
    /** Swipe up or pinch out: go full screen. Null when the host has no full screen. */
    val onEnterFullscreen: (() -> Unit)? = null,
    /** Swipe down: leave full screen. */
    val onExitFullscreen: (() -> Unit)? = null,
    /** The countdown after the end of a video ran out. */
    val onUpNext: () -> Unit = {},
    /** Cancel on the countdown. */
    val onUpNextCancel: () -> Unit = {},
    /** A finger holds the video at 2x, or has let go: told before the speed goes up and after it is back. */
    val onHold: (Boolean) -> Unit = {},
    val onPictureInPicture: (() -> Unit)? = null,
    val onRetry: () -> Unit = {},
    val onBack: (() -> Unit)? = null,
    /** Shares the video's address at the current position; null hides the entry. */
    val onShareAtTime: ((positionSeconds: Int) -> Unit)? = null,
    /** Sends the video, from the current position, to a TV; null hides the entry. */
    val onPlayOnTv: ((positionSeconds: Int) -> Unit)? = null,
    /** Sets the sleep timer; null hides the entry in the settings sheet. */
    val onSleep: ((Sleep) -> Unit)? = null,
    /** Flips autoplay; null hides the switch. */
    val onAutoplay: ((Boolean) -> Unit)? = null,
)

private const val SEEK_STEP_MS = 10_000L
private const val HIDE_AFTER_MS = 3_500L
private const val UNLOCK_SHOWN_MS = 3_000L
private const val HOLD_SPEED = 2f
private const val SWIPE_DP = 64
private const val CHIP_MS = 1_200L
private const val UP_NEXT_SECONDS = 5

/**
 * Watches a vertical swipe without taking it from anyone: up on the inline player enters full screen, down in full screen
 * leaves it. A swipe down on the inline player belongs to the sheet, which follows the finger; a second finger makes it a pinch.
 */
private fun Modifier.swipeToFullscreen(fullscreen: Boolean, actions: PlayerActions): Modifier = pointerInput(fullscreen, actions) {
    val limit = SWIPE_DP.dp.toPx()
    awaitEachGesture {
        val first = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var dx = 0f
        var dy = 0f
        var fingers = 1
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            fingers = maxOf(fingers, event.changes.size)
            val change = event.changes.firstOrNull { it.id == first.id } ?: break
            dx += change.position.x - change.previousPosition.x
            dy += change.position.y - change.previousPosition.y
        } while (event.changes.any { it.pressed })
        if (fingers == 1 && abs(dy) > abs(dx)) {
            if (dy < -limit && !fullscreen) actions.onEnterFullscreen?.invoke()
            else if (dy > limit && fullscreen) actions.onExitFullscreen?.invoke()
        }
    }
}

/**
 * Keeps a pinch or a swipe from also being a tap or a hold: once a second finger is down, or in full screen the first one
 * has travelled, the changes are taken from the tap detector. It goes after the pinch and swipe watchers, which read them
 * first. Outside full screen a one-finger drag is the sheet's, and is left alone.
 */
private fun Modifier.tapOrHoldOnly(fullscreen: Boolean): Modifier = pointerInput(fullscreen) {
    awaitEachGesture {
        val first = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var other = false
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val travelled = fullscreen && event.changes.any { it.id == first.id && (it.position - first.position).getDistance() > viewConfiguration.touchSlop }
            if (event.changes.size >= 2 || travelled) other = true
            if (other) event.changes.forEach { it.consume() }
        } while (event.changes.any { it.pressed })
    }
}

/**
 * The video, YouTube-style controls over it, and the caption lines. Stateless apart from what the
 * gestures need: it reads the [player] and [state] it is given and asks [actions] for the rest.
 *
 * Tap shows or hides the controls, double tap on the left or right half jumps 10 s back or forward,
 * holding plays at 2x until release.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerContent(
    player: Player,
    state: PlayerUiState,
    captions: CaptionTimeline?,
    actions: PlayerActions,
    modifier: Modifier = Modifier,
    fullscreen: Boolean = false,
    inPictureInPicture: Boolean = false,
    controlsInitiallyVisible: Boolean = true,
    captionStyle: CaptionStyle = CaptionStyle(),
    /** The video ended and the next one is about to start: shows the countdown. */
    upNext: Boolean = false,
    /** The video the countdown leads to, when it is known: the card names it. */
    nextUp: QueueEntry? = null,
    /** The pictures of the seek preview; null leaves it with the time only. */
    frames: FrameSource? = null,
    /** False while the sheet is a bar or moves: the controls and gestures are off and the video is only shown. */
    interactive: Boolean = true,
    /** Whether the controls and the other things drawn over the video are there at all (not while the sheet is a bar). */
    chromeVisible: Boolean = true,
    /** How opaque the things over the video are, read where they are drawn, so a drag fades them without recomposing. */
    chromeAlpha: () -> Float = { 1f },
    sleep: Sleep = Sleep.Off,
    autoplay: Boolean = false,
    /** The playlist being played; its neighbours take the previous and next buttons and its sheet opens from the top bar. */
    queue: PlayerQueue? = null,
    queueRequest: Int = 0,
    /** What fills the video when it ends and nothing plays on (autoplay off, no playlist): suggestions and Replay; null leaves the end as it was. */
    endSuggestions: EndSuggestions? = null,
) {
    val playerSnapshot by rememberPlayerSnapshot(player)
    val snapshot = playerSnapshot.during(state.phase)
    var controlsVisible by remember { mutableStateOf(controlsInitiallyVisible) }
    var interaction by remember { mutableIntStateOf(0) }
    var showChapters by remember { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    LaunchedEffect(queueRequest) { if (queueRequest > 0 && queue != null) showQueue = true }
    // An emptied queue takes its sheet along: it does not come back by itself with the next video queued.
    LaunchedEffect(queue == null) { if (queue == null) showQueue = false }
    var showSettings by remember { mutableStateOf(false) }
    // Loop is for the video on screen: the next one starts without it, as in the YouTube app.
    var loop by remember(state.videoId) { mutableStateOf(false) }
    val repeatOne = queue?.repeat == QueueRepeat.One && queue.current
    // The end of the queue's repeat one turns repeating off; a loop chosen here stays.
    LaunchedEffect(loop, state.videoId, repeatOne) {
        if (loop) player.repeatMode = Player.REPEAT_MODE_ONE
        else if (!repeatOne) player.repeatMode = Player.REPEAT_MODE_OFF
    }
    var jump by remember { mutableStateOf<Jump?>(null) }
    var holding by remember { mutableStateOf(false) }
    var fillFrame by rememberSaveable { mutableStateOf(false) }
    // The screen lock of full screen: touches do nothing but ask for the unlock button, which goes away by itself.
    var locked by rememberSaveable { mutableStateOf(false) }
    var unlockShown by remember { mutableStateOf(false) }
    LaunchedEffect(fullscreen) { if (!fullscreen) locked = false }
    LaunchedEffect(locked, unlockShown) {
        if (locked && unlockShown) { delay(UNLOCK_SHOWN_MS); unlockShown = false }
    }
    var chip by remember { mutableStateOf<Zoom?>(null) }
    var scrubMs by remember { mutableStateOf<Long?>(null) }
    var containerAspect by remember { mutableFloatStateOf(0f) }
    val accumulator = remember { SeekAccumulator() }
    val clock = remember { { System.nanoTime() / 1_000_000 } }
    val sheetOpen = showChapters || showSettings || showQueue

    fun touched() { interaction++ }
    fun seekBy(delta: Long) {
        val max = snapshot.durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE
        player.seekTo((player.currentPosition + delta).coerceIn(0, max))
    }

    LaunchedEffect(controlsVisible, snapshot.isPlaying, interaction, sheetOpen) {
        if (controlsVisible && snapshot.isPlaying && !sheetOpen) {
            delay(HIDE_AFTER_MS)
            controlsVisible = false
        }
    }
    LaunchedEffect(jump) {
        if (jump != null) {
            delay(700)
            jump = null
        }
    }
    LaunchedEffect(chip) {
        if (chip != null) {
            delay(CHIP_MS)
            chip = null
        }
    }
    // Zoom belongs to full screen: leaving it shows the video as it is again.
    LaunchedEffect(fullscreen) { if (!fullscreen) fillFrame = false }
    val filled = fillFrame && fullscreen

    val videoPlayerLabel = stringResource(R.string.video_player)
    val loadingLabel = stringResource(R.string.loading)
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Box(modifier = modifier.background(Color.Black).onSizeChanged { containerAspect = if (it.height > 0) it.width.toFloat() / it.height else 0f }.semantics { contentDescription = videoPlayerLabel }) {
            // Fit keeps the video's own shape and letterboxes the rest; pinching out in full screen fills
            // the frame (cropping the edges), pinching in fits again.
            val presentation = rememberPresentationState(player)
            Box(Modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.Center) {
                VideoFrame(snapshot.videoAspect, if (filled) FrameMode.FILL else FrameMode.FIT, Modifier.fillMaxSize()) {
                    PlayerSurface(player = player, surfaceType = SURFACE_TYPE_SURFACE_VIEW, modifier = Modifier.fillMaxSize())
                }
                // Black until the first frame, so the surface never shows what was there before. The video being replaced
                // stays in the player while the next one loads, so the load is covered too.
                SurfaceCover(presentation.coverSurface || state.phase == Phase.LOADING, Modifier.matchParentSize())
            }

            val viewConfig = LocalViewConfiguration.current
            if (chromeVisible) Box(Modifier.fillMaxSize().graphicsLayer { alpha = chromeAlpha() }) {
                if (interactive && locked) {
                    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onTap = { unlockShown = true }) })
                    if (unlockShown) {
                        val unlock = stringResource(R.string.unlock_screen)
                        IconButton(
                            onClick = { locked = false; unlockShown = false; controlsVisible = true; touched() },
                            modifier = Modifier.align(Alignment.CenterStart).padding(start = 24.dp).testTag("unlock-screen"),
                            colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = Color.Black.copy(alpha = 0.6f), contentColor = Color.White),
                        ) { Icon(Icons.Filled.LockOpen, contentDescription = unlock) }
                    }
                } else if (interactive) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .pointerInput(fullscreen) {
                                // Watches two fingers without consuming anything, so taps and holds still work.
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                    var zoom = 1f
                                    var two = false
                                    do {
                                        val event = awaitPointerEvent(PointerEventPass.Initial)
                                        if (event.changes.size >= 2) {
                                            two = true
                                                        zoom *= event.calculateZoom()
                                        }
                                    } while (event.changes.any { it.pressed })
                                    if (two) {
                                        if (!fullscreen) {
                                            if (zoom >= ZoomPolicy.FILL_AT) actions.onEnterFullscreen?.invoke()
                                        } else {
                                            val canFill = ZoomPolicy.canFill(snapshot.videoAspect, containerAspect)
                                            ZoomPolicy.target(zoom, fillFrame, canFill)?.let { fillFrame = it == Zoom.FILL; chip = it }
                                        }
                                    }
                                }
                            }
                            .swipeToFullscreen(fullscreen, actions)
                            .tapOrHoldOnly(fullscreen)
                            .pointerInput(player) {
                                detectTapGestures(
                                    onTap = { at ->
                                        // A tap right after a double tap is one more jump on that side, as in the YouTube app.
                                        if (accumulator.isActive(clock())) {
                                            val side = if (at.x < size.width / 2f) Side.BACK else Side.FORWARD
                                            val total = accumulator.add(side, clock())
                                            seekBy(accumulator.stepMs(side))
                                            jump = Jump(side, total)
                                        } else {
                                            controlsVisible = !controlsVisible; touched()
                                        }
                                    },
                                    // A hold is not a tap: letting go only ends the 2x.
                                    onLongPress = {},
                                    onDoubleTap = { at ->
                                        val side = if (at.x < size.width / 2f) Side.BACK else Side.FORWARD
                                        val total = accumulator.add(side, clock())
                                        seekBy(accumulator.stepMs(side))
                                        jump = Jump(side, total)
                                    },
                                    onPress = {
                                        coroutineScope {
                                            var previous = 1f
                                            val job = launch {
                                                delay(viewConfig.longPressTimeoutMillis)
                                                previous = player.playbackParameters.speed
                                                actions.onHold(true)
                                                player.setPlaybackSpeed(HOLD_SPEED)
                                                holding = true
                                            }
                                            tryAwaitRelease()
                                            job.cancel()
                                            if (holding) {
                                                holding = false
                                                player.setPlaybackSpeed(previous)
                                                actions.onHold(false)
                                            }
                                        }
                                    },
                                )
                            },
                    )
                }

                jump?.let { SeekRipple(it, Modifier.align(if (it.side == Side.BACK) Alignment.CenterStart else Alignment.CenterEnd)) }
                if (holding) Badge("2x", Modifier.align(Alignment.TopCenter).padding(top = 16.dp))
                chip?.let { Badge(stringResource(if (it == Zoom.FILL) R.string.zoom_fill else R.string.zoom_original), Modifier.align(Alignment.TopCenter).padding(top = 16.dp)) }

                when {
                    // Clear of the back and next buttons in the corners.
                    state.phase == Phase.FAILED -> ErrorPanel(state.failure, actions.onRetry, Modifier.align(Alignment.Center).padding(horizontal = 32.dp))
                    (state.phase == Phase.LOADING || (snapshot.isBuffering && state.phase == Phase.READY)) && !(controlsVisible && !inPictureInPicture) ->
                        BufferingIndicator(Modifier.align(Alignment.Center).semantics { contentDescription = loadingLabel })
                }

                // The controls are away after a failure; leaving and skipping stay.
                if (state.phase == Phase.FAILED && interactive && !inPictureInPicture) {
                    actions.onBack?.let { back ->
                        IconButton(onClick = back, modifier = Modifier.align(Alignment.TopStart).padding(horizontal = 4.dp)) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                        }
                    }
                    if (queue?.hasNext == true) IconButton(onClick = { queue.openNext() }, modifier = Modifier.align(Alignment.TopEnd).padding(horizontal = 4.dp)) {
                        Icon(Icons.Filled.SkipNext, contentDescription = stringResource(R.string.next_video))
                    }
                }

                if (!controlsVisible && !inPictureInPicture && state.phase == Phase.READY && snapshot.durationMs > 0) {
                    LinearProgressIndicator(
                        progress = { (snapshot.positionMs.toFloat() / snapshot.durationMs).coerceIn(0f, 1f) },
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(2.dp),
                        gapSize = 0.dp,
                        drawStopIndicator = {},
                    )
                }

                if (upNext && snapshot.ended && !inPictureInPicture) {
                    UpNext(nextUp, actions.onUpNext, actions.onUpNextCancel, Modifier.align(Alignment.Center))
                }

                val endScreen = endSuggestions != null && endSuggestions.items.size >= 2 && snapshot.ended && !upNext && !inPictureInPicture && state.phase == Phase.READY && interactive && chromeVisible
                if (endScreen) EndScreen(endSuggestions!!, { player.seekTo(0); player.play() }, Modifier.fillMaxSize())

                AnimatedVisibility(
                    visible = controlsVisible && !locked && !inPictureInPicture && state.phase != Phase.FAILED && !(upNext && snapshot.ended) && !endScreen,
                    enter = fadeIn(), exit = fadeOut(),
                ) {
                    Controls(
                        player = player,
                        state = state,
                        snapshot = snapshot,
                        actions = actions,
                        fullscreen = fullscreen,
                        onTouched = ::touched,
                        onShowChapters = { showChapters = true },
                        onShowSettings = { showSettings = true },
                        onShowQueue = { showQueue = true },
                        onLock = if (fullscreen && interactive) ({ locked = true; unlockShown = false; controlsVisible = false }) else null,
                        autoplay = autoplay,
                        queue = queue,
                        scrubMs = scrubMs,
                        onScrub = { scrubMs = it },
                        frames = frames,
                    )
                }

                if (!inPictureInPicture) {
                    CaptionLayer(
                        timeline = captions,
                        positionMs = snapshot.positionMs,
                        modifier = Modifier.fillMaxSize().then(if (fullscreen) Modifier.windowInsetsPadding(WindowInsets.displayCutout) else Modifier),
                        style = captionStyle,
                        fullscreen = fullscreen,
                        // The seek bar, clock and chapter row are over the usual place; the lines stand above them.
                        // The small portrait video has its clock row higher in proportion, so the lines go up further there.
                        raise = if (controlsVisible) (if (state.chapters.at(snapshot.positionMs) != null) 80.dp else 52.dp) + (if (fullscreen) 0.dp else 12.dp) else 0.dp,
                    )
                }
            }
        }
    }

    if (showQueue && queue != null) QueueSheet(queue, onDismiss = { showQueue = false })
    if (showChapters) {
        ChapterSheet(state.chapters, snapshot.positionMs, frames = frames, onSelect = { player.seekTo(it); showChapters = false }, onDismiss = { showChapters = false })
    }
    if (showSettings) {
        SettingsSheet(
            state = state,
            speed = snapshot.speed,
            onQuality = actions.onQuality,
            onSpeed = { player.setPlaybackSpeed(it) },
            onCaptionsOff = { actions.onCaptionsOn(false) },
            onCaptionTrack = actions.onCaptionTrack,
            // A position in a live is nobody else's: no time to share, and a TV starts where the live is.
            onShareAtTime = actions.onShareAtTime?.takeUnless { state.isLive }?.let { share -> { share((snapshot.positionMs / 1000).toInt()) } },
            onPlayOnTv = actions.onPlayOnTv?.let { play -> { play((snapshot.positionMs / 1000).toInt()) } },
            sleep = sleep,
            onSleep = actions.onSleep,
            loop = loop,
            onLoop = if (queue?.repeat == QueueRepeat.One && queue.current) null else { on -> loop = on },
            onDismiss = { showSettings = false },
        )
    }
}

private data class Jump(val side: Side, val seconds: Int)

/** The half of the video a double tap landed on, lit for a moment with the seconds jumped so far. */
@Composable
private fun SeekRipple(jump: Jump, modifier: Modifier) {
    val shape = if (jump.side == Side.BACK) RoundedCornerShape(topEndPercent = 50, bottomEndPercent = 50) else RoundedCornerShape(topStartPercent = 50, bottomStartPercent = 50)
    Box(modifier.fillMaxHeight().fillMaxWidth(0.4f).clip(shape).background(Color.White.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(if (jump.side == Side.BACK) Icons.Filled.FastRewind else Icons.Filled.FastForward, contentDescription = null, modifier = Modifier.size(32.dp))
            Text(stringResource(R.string.seek_seconds, jump.seconds), style = MaterialTheme.typography.labelLarge)
        }
    }
}

/**
 * After the end of a video with autoplay on: a countdown to the next one, and a way out. With the next video known the
 * card names it (a tap plays it now), as YouTube does; without, only the count shows.
 */
@Composable
private fun UpNext(next: QueueEntry?, onNext: () -> Unit, onCancel: () -> Unit, modifier: Modifier) {
    var left by remember { mutableIntStateOf(UP_NEXT_SECONDS) }
    val go by rememberUpdatedState(onNext)
    LaunchedEffect(Unit) {
        while (left > 0) {
            delay(1_000)
            left--
        }
        go()
    }
    val ring: @Composable () -> Unit = {
        Box(contentAlignment = Alignment.Center) {
            CircularProgressIndicator(progress = { left / UP_NEXT_SECONDS.toFloat() }, modifier = Modifier.size(48.dp))
            Text("$left", style = MaterialTheme.typography.titleMedium)
        }
    }
    Column(modifier.padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (next == null) {
            ring()
            Text(stringResource(R.string.up_next_in, left), style = MaterialTheme.typography.titleMedium)
        } else {
            Card(onClick = onNext, modifier = Modifier.widthIn(max = 420.dp).testTag("up-next-card")) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ring()
                    Column(Modifier.weight(1f)) {
                        Text(next.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (next.author.isNotBlank()) Text(next.author, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        TextButton(onClick = onCancel) { Text(stringResource(R.string.up_next_cancel)) }
    }
}

@Composable
internal fun Badge(text: String, modifier: Modifier) {
    Surface(color = Color.Black.copy(alpha = 0.6f), contentColor = Color.White, shape = MaterialTheme.shapes.large, modifier = modifier) {
        Text(text, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
internal fun ErrorPanel(failure: PlayerFailure?, onRetry: () -> Unit, modifier: Modifier) {
    // Waiting for a stream to start is not an error.
    val scheme = MaterialTheme.colorScheme
    val upcoming = failure?.kind == PlayerFailure.Kind.UPCOMING
    Surface(color = if (upcoming) scheme.surfaceContainerHigh else scheme.errorContainer, contentColor = if (upcoming) scheme.onSurface else scheme.onErrorContainer, shape = MaterialTheme.shapes.large, modifier = modifier.padding(16.dp)) {
        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(failureTitle(failure)), style = MaterialTheme.typography.titleMedium)
            // The reason gives way at large text, not the button under it.
            failure?.userReason?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) }
            if (failure == null || failure.retryable) Button(onClick = onRetry) { Text(stringResource(R.string.try_again)) }
        }
    }
}

internal fun failureTitle(failure: PlayerFailure?): Int = when (failure?.kind) {
    PlayerFailure.Kind.BOT_CHECK -> R.string.failure_bot
    PlayerFailure.Kind.UNAVAILABLE -> R.string.failure_unavailable
    PlayerFailure.Kind.UPCOMING -> R.string.failure_upcoming
    PlayerFailure.Kind.SIGN_IN -> R.string.failure_sign_in
    PlayerFailure.Kind.NETWORK -> R.string.failure_network
    else -> R.string.failure_other
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Controls(
    player: Player,
    state: PlayerUiState,
    snapshot: PlayerSnapshot,
    actions: PlayerActions,
    fullscreen: Boolean,
    onTouched: () -> Unit,
    onShowChapters: () -> Unit,
    onShowSettings: () -> Unit,
    onShowQueue: () -> Unit,
    onLock: (() -> Unit)?,
    autoplay: Boolean,
    queue: PlayerQueue?,
    scrubMs: Long?,
    onScrub: (Long?) -> Unit,
    frames: FrameSource?,
) {
    val loadingLabel = stringResource(R.string.loading)
    val chapters = state.chapters
    val scrim = Color.Black.copy(alpha = 0.45f)
    // Text over the video grows with the system font only up to 1.3x; the video area cannot grow with it.
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, minOf(density.fontScale, 1.3f))) {
    Column(Modifier.fillMaxSize().background(scrim).then(if (fullscreen) Modifier.windowInsetsPadding(WindowInsets.displayCutout) else Modifier)) {
        // Top bar.
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            actions.onBack?.let { back ->
                IconButton(onClick = { onTouched(); back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back)) }
            }
            Text(
                state.title.orEmpty(),
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            )
            actions.onAutoplay?.let { flip ->
                val label = stringResource(R.string.autoplay)
                Switch(
                    checked = autoplay, onCheckedChange = { onTouched(); flip(it) },
                    thumbContent = { Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(SwitchDefaults.IconSize)) },
                    modifier = Modifier.semantics { contentDescription = label },
                )
            }
            if (queue != null) {
                IconButton(onClick = { onTouched(); onShowQueue() }) { Icon(Icons.AutoMirrored.Filled.PlaylistPlay, contentDescription = stringResource(R.string.queue)) }
            }
            if (state.captionTracks.isNotEmpty()) {
                IconButton(onClick = { onTouched(); actions.onCaptionsOn(!state.captionsOn) }) {
                    Icon(
                        if (state.captionsOn) Icons.Filled.ClosedCaption else Icons.Filled.ClosedCaptionOff,
                        contentDescription = if (state.captionsOn) stringResource(R.string.captions_turn_off) else stringResource(R.string.captions_turn_on),
                    )
                }
            }
            actions.onPictureInPicture?.let { pip ->
                IconButton(onClick = { onTouched(); pip() }) { Icon(Icons.Filled.PictureInPictureAlt, contentDescription = stringResource(R.string.picture_in_picture)) }
            }
            IconButton(onClick = { onTouched(); onShowSettings() }) { Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.settings)) }
        }

        // Centre transport.
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
        // While the thumb is held the preview over it says where it is; the buttons make room for it.
        if (scrubMs == null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // A playlist's neighbours take these two places; the chapters stay reachable from the bar under the seek line.
            if (queue != null) {
                IconButton(onClick = { onTouched(); queue.previousIndex?.let(queue.onSelect) }, enabled = queue.hasPrevious) {
                    Icon(Icons.Filled.SkipPrevious, contentDescription = stringResource(R.string.previous_video))
                }
            } else if (!chapters.isEmpty) {
                IconButton(onClick = { onTouched(); chapters.previous(snapshot.positionMs)?.let(player::seekTo) }) {
                    Icon(Icons.Filled.SkipPrevious, contentDescription = stringResource(R.string.previous_chapter))
                }
            }
            IconButton(onClick = { onTouched(); player.seekTo((player.currentPosition - 10_000).coerceAtLeast(0)) }) {
                Icon(Icons.Filled.Replay10, contentDescription = stringResource(R.string.back_10))
            }
            if (snapshot.isBuffering || state.phase == Phase.LOADING) BufferingIndicator(Modifier.semantics { contentDescription = loadingLabel }) else IconButton(
                onClick = {
                    onTouched()
                    when {
                        snapshot.ended -> player.seekTo(0).also { player.play() }
                        snapshot.playWhenReady -> player.pause()
                        else -> player.play()
                    }
                },
                modifier = Modifier.size(64.dp),
                colors = IconButtonDefaults.iconButtonColors(contentColor = Color.White),
            ) {
                Icon(
                    when {
                        snapshot.ended -> Icons.Filled.Replay
                        snapshot.playWhenReady -> Icons.Filled.Pause
                        else -> Icons.Filled.PlayArrow
                    },
                    contentDescription = when {
                        snapshot.ended -> stringResource(R.string.replay)
                        snapshot.playWhenReady -> stringResource(R.string.pause)
                        else -> stringResource(R.string.play)
                    },
                    modifier = Modifier.size(40.dp),
                )
            }
            IconButton(onClick = { onTouched(); player.seekTo(player.currentPosition + 10_000) }) {
                Icon(Icons.Filled.Forward10, contentDescription = stringResource(R.string.forward_10))
            }
            if (queue != null) {
                IconButton(onClick = { onTouched(); queue.openNext() }, enabled = queue.hasNext) {
                    Icon(Icons.Filled.SkipNext, contentDescription = stringResource(R.string.next_video))
                }
            } else if (!chapters.isEmpty) {
                IconButton(onClick = { onTouched(); chapters.next(snapshot.positionMs)?.let(player::seekTo) }, enabled = chapters.next(snapshot.positionMs) != null) {
                    Icon(Icons.Filled.SkipNext, contentDescription = stringResource(R.string.next_chapter))
                }
            }
        }

        }

        // Bottom: time, seekbar with chapter markers, chapter title.
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // A live has no length to count against: the button says where the viewer is and goes back to the edge.
                if (state.isLive) Box(Modifier.weight(1f)) {
                    LiveButton(snapshot.behindLive) { onTouched(); player.seekToDefaultPosition(); player.play() }
                } else Text(
                    "${formatClock(scrubMs ?: snapshot.positionMs)} / ${formatClock(snapshot.durationMs.takeIf { it > 0 } ?: state.durationMs)}",
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                if (snapshot.speed != 1f) {
                    Text(formatSpeed(snapshot.speed), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(end = 8.dp))
                }
                onLock?.let { lock ->
                    IconButton(onClick = lock, modifier = Modifier.testTag("lock-screen")) {
                        Icon(Icons.Filled.Lock, contentDescription = stringResource(R.string.lock_screen))
                    }
                }
                actions.onFullscreen?.let { toggle ->
                    IconButton(onClick = { onTouched(); toggle() }) {
                        Icon(if (fullscreen) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen, contentDescription = if (fullscreen) stringResource(R.string.fullscreen_exit) else stringResource(R.string.fullscreen))
                    }
                }
            }
            Seekbar(player, state, snapshot, frames, fullscreen, onTouched, onScrub)
            chapters.at(snapshot.positionMs)?.let { chapter ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = androidx.compose.ui.semantics.Role.Button) { onTouched(); onShowChapters() }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(chapter.title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = stringResource(R.string.show_chapters), modifier = Modifier.size(20.dp))
                }
            }
        }
    }
    }
}

/** Filled at the live edge, outlined behind it. */
@Composable
private fun LiveButton(behind: Boolean, onClick: () -> Unit) {
    val label = stringResource(it.micheledg.materialious.ui.R.string.live_now)
    if (behind) OutlinedButton(onClick = onClick, colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)) { Text(label, maxLines = 1) }
    else Button(onClick = onClick) { Text(label, maxLines = 1) }
}

/**
 * A stock [Slider] with a gap in the track at each chapter start and the SponsorBlock bands. The thumb is a small dot that
 * grows while it is held, as in the YouTube app; while it is held a preview floats over it with the frame at that time
 * (from the storyboard, when the video has one), the time and the chapter.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Seekbar(player: Player, state: PlayerUiState, snapshot: PlayerSnapshot, frames: FrameSource?, fullscreen: Boolean, onTouched: () -> Unit, onScrub: (Long?) -> Unit) {
    val seekBarLabel = stringResource(R.string.seek_bar)
    val duration = (snapshot.durationMs.takeIf { it > 0 } ?: state.durationMs).coerceAtLeast(1)
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    var width by remember { mutableIntStateOf(0) }
    val gap = MaterialTheme.colorScheme.scrim.copy(alpha = 0.9f)
    val starts = state.chapters.list.drop(1).map { it.startMs.toFloat() / duration }
    val bands = state.segments.map { Triple(it.startMs.toFloat() / duration, it.endMs.toFloat() / duration, sponsorColor(it.category)) }
    Box(Modifier.fillMaxWidth().onSizeChanged { width = it.width }) {
        Slider(
            value = if (dragging) dragValue else (snapshot.positionMs.toFloat() / duration).coerceIn(0f, 1f),
            onValueChange = { dragging = true; dragValue = it; onScrub((it * duration).toLong()); onTouched() },
            onValueChangeFinished = {
                dragging = false
                onScrub(null)
                player.seekTo((dragValue * duration).toLong())
            },
            enabled = duration > 1,
            modifier = Modifier.fillMaxWidth().semantics {
                contentDescription = seekBarLabel
                stateDescription = "%d:%02d / %d:%02d".format(snapshot.positionMs / 60000, snapshot.positionMs / 1000 % 60, (duration / 60000).toLong(), (duration / 1000 % 60).toLong())
            },
            thumb = { SeekThumb(dragging) },
            track = { sliderState: SliderState ->
                Box(
                    Modifier.drawWithContent {
                        drawContent()
                        for ((from, to, color) in bands) {
                            val x0 = from.coerceIn(0f, 1f) * size.width
                            val x1 = to.coerceIn(0f, 1f) * size.width
                            drawRect(color, Offset(x0, size.height / 2 - 2.dp.toPx()), androidx.compose.ui.geometry.Size((x1 - x0).coerceAtLeast(2.dp.toPx()), 4.dp.toPx()))
                        }
                        for (f in starts) {
                            val x = f * size.width
                            drawLine(gap, Offset(x, 0f), Offset(x, size.height), strokeWidth = 3.dp.toPx())
                        }
                    },
                ) { SliderDefaults.Track(sliderState, modifier = Modifier.height(4.dp), thumbTrackGapSize = 0.dp, trackInsideCornerSize = 0.dp, drawStopIndicator = null) }
            },
        )
        if (dragging) {
            val at = (dragValue * duration).toLong()
            // The thumb sits half its box in from each end; the preview is centred on it and kept inside the bar.
            val centre = with(LocalDensity.current) { SEEK_THUMB_BOX.toPx() / 2f } + dragValue * (width - with(LocalDensity.current) { SEEK_THUMB_BOX.toPx() })
            SeekPreview(at, state.chapters.at(at)?.title, frames, fullscreen, centre, width)
        }
    }
}

private val SEEK_THUMB_BOX = 20.dp
private val SEEK_DOT = 12.dp
private val SEEK_DOT_HELD = 20.dp

/** The seek bar's thumb: a round dot in a box of fixed size (so the track does not move when it grows), larger while held. */
@Composable
private fun SeekThumb(held: Boolean) {
    val size by androidx.compose.animation.core.animateDpAsState(if (held) SEEK_DOT_HELD else SEEK_DOT, label = "seek thumb")
    Box(Modifier.size(SEEK_THUMB_BOX), contentAlignment = Alignment.Center) {
        Box(Modifier.size(size).background(MaterialTheme.colorScheme.primary, CircleShape))
    }
}

/** Floats above the seek bar, centred on [centre] pixels (kept inside [width]): the frame at [positionMs], the time and the chapter. */
@Composable
private fun SeekPreview(positionMs: Long, chapter: String?, frames: FrameSource?, fullscreen: Boolean, centre: Float, width: Int) {
    var frame by remember(frames) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    // Asked per quarter second: the same tile is the same answer, and a newer position cancels the one still being fetched.
    LaunchedEffect(frames, positionMs / 250) {
        frames?.frameAt(positionMs)?.let { frame = it }
    }
    val gapPx = with(LocalDensity.current) { 12.dp.roundToPx() }
    Column(
        Modifier.layout { measurable, constraints ->
            val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0, maxWidth = Constraints.Infinity, maxHeight = Constraints.Infinity))
            // Zero size in the layout, so the bar keeps its own; the preview is drawn above it.
            layout(0, 0) {
                val x = (centre - placeable.width / 2f).roundToInt().coerceIn(0, (width - placeable.width).coerceAtLeast(0))
                placeable.place(x, -placeable.height - gapPx)
            }
        },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        frame?.let {
            androidx.compose.foundation.Image(
                bitmap = it, contentDescription = null,
                modifier = Modifier.width(if (fullscreen) 176.dp else 128.dp).aspectRatio(it.width.toFloat() / it.height).clip(RoundedCornerShape(8.dp)).background(Color.Black),
            )
            Spacer(Modifier.height(4.dp))
        }
        Surface(color = Color.Black.copy(alpha = 0.7f), contentColor = Color.White, shape = RoundedCornerShape(50)) {
            Text(formatClock(positionMs), Modifier.padding(horizontal = 10.dp, vertical = 2.dp), style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
        chapter?.let { Text(it, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp).padding(top = 2.dp)) }
    }
}

/** The colour SponsorBlock gives each category in its own player; no Material role stands for these, so they keep their convention. */
internal fun sponsorColor(category: String): Color = when (category) {
    "sponsor" -> Color(0xFF00D400)
    "selfpromo" -> Color(0xFFFFFF00)
    "interaction" -> Color(0xFFCC00FF)
    "intro" -> Color(0xFF00FFFF)
    "outro" -> Color(0xFF0202ED)
    "preview" -> Color(0xFF008FD6)
    "music_offtopic" -> Color(0xFFFF9900)
    "filler" -> Color(0xFF7300FF)
    "poi_highlight" -> Color(0xFFFF1684)
    else -> Color(0xFF9E9E9E)
}

/**
 * The buffering ring: a full 48 dp circular indicator in white on a dark disc, 64 dp square like the
 * play button it replaces. Its stroke is inset by the indicator itself, so the arc is never clipped.
 */
@Composable
internal fun BufferingIndicator(modifier: Modifier = Modifier) {
    Box(modifier.size(64.dp).background(Color.Black.copy(alpha = 0.45f), CircleShape), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.size(40.dp), color = Color.White, strokeWidth = 4.dp, trackColor = Color.White.copy(alpha = 0.25f), strokeCap = androidx.compose.ui.graphics.StrokeCap.Round)
    }
}
