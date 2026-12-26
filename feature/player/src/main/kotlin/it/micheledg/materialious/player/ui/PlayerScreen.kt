package it.micheledg.materialious.player.ui

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.os.PowerManager
import android.util.Rational
import android.view.OrientationEventListener
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import it.micheledg.materialious.player.Phase
import it.micheledg.materialious.player.PlayerQueue
import it.micheledg.materialious.player.QueueRepeat
import androidx.media3.common.Player
import it.micheledg.materialious.player.playback.Sleep
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import it.micheledg.materialious.player.PlaybackController
import it.micheledg.materialious.player.QueueEntry
import it.micheledg.materialious.player.PlayerUiState
import it.micheledg.materialious.player.PlayerEnvironment
import it.micheledg.materialious.player.R
import it.micheledg.materialious.player.SkipNotice
import androidx.compose.material3.SnackbarDuration
import it.micheledg.materialious.ui.LocalCovered
import it.micheledg.materialious.ui.LocalDarkTheme
import it.micheledg.materialious.ui.NoticeHost
import it.micheledg.materialious.ui.notice
import it.micheledg.materialious.ui.sponsorCategoryName
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.launch

/**
 * The player of a video: plays [videoId] through the app's one [PlaybackController] in a [PlayerSheet], which is the full
 * page and the minimised bar and everything between, goes to full screen in landscape, enters picture in picture, and keeps playing in the
 * background through the media session service. The picture is one surface for the whole time the player is up: minimising
 * and expanding move it, they never recreate it, so nothing reloads. Leaving the composition (the bar's close) stops playback;
 * the app going to the background does not.
 *
 * The host activity must declare `android:supportsPictureInPicture="true"` and handle
 * `orientation|screenSize|smallestScreenSize|screenLayout|keyboardHidden` itself, so a rotation does
 * not restart the video.
 *
 * [below] is drawn under the video when it is not full screen (title, description, comments).
 */
@Composable
fun PlayerScreen(
    videoId: String,
    environment: PlayerEnvironment,
    sheet: PlayerSheetState,
    dock: SheetDock,
    modifier: Modifier = Modifier,
    startPositionMs: Long = 0,
    /** The video is loaded and waits for Play. */
    startPaused: Boolean = false,
    /** The bar was closed (button or swipe): the host removes the player, which stops the video. */
    onClose: () -> Unit = {},
    /** Shares the video's address at a position in seconds; null leaves the entry out of the player menu. */
    onShareAtTime: ((positionSeconds: Int) -> Unit)? = null,
    /** Sends the video to a TV from a position in seconds; null leaves the entry out of the player menu. */
    onPlayOnTv: ((positionSeconds: Int) -> Unit)? = null,
    /** The playlist being played, if any. */
    queue: PlayerQueue? = null,
    /** Each change of the number opens the queue sheet (the snackbar's View). */
    queueRequest: Int = 0,
    /** The grid of suggestions over a video that ended with nothing to play on; null leaves it out. */
    endSuggestions: it.micheledg.materialious.player.EndSuggestions? = null,
    /** Called when the autoplay switch on the player is flipped, to write the setting back; null hides the switch. */
    onAutoplayChanged: ((Boolean) -> Unit)? = null,
    /** What the bar names the video when the player has no title of its own (plain streams carry none until the web response arrives). */
    fallbackTitle: String? = null,
    fallbackAuthor: String? = null,
    /** The position the video resumed at from the history: a toast says so once; 0 says nothing (a link's time, a fresh start). */
    resumedAtMs: Long = 0,
    below: @Composable ColumnScope.() -> Unit = {},
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val controller = remember { PlaybackController.get(context) }
    val state by controller.state.collectAsState()
    val captions by controller.captions.collectAsState()
    val frames by controller.frames.collectAsState()
    val snapshot by rememberPlayerSnapshot(controller.player)
    val upNext by controller.upNext.collectAsState()
    val sleep by controller.sleep.collectAsState()
    val autoplay by controller.autoplay.collectAsState()
    val nextUp by androidx.compose.runtime.produceState<QueueEntry?>(null, upNext, environment) {
        value = if (upNext) runCatching { environment.nextUp?.invoke() }.getOrNull() else null
    }
    val vertical = isVertical(snapshot.videoAspect)
    val scope = rememberCoroutineScope()

    val prefs = environment.prefs
    LaunchedEffect(videoId) {
        // Only the activity was made again: the video is still in the player, and goes on as it was.
        val inPlayer = controller.state.value.let { it.videoId == videoId && it.phase != Phase.IDLE && it.phase != Phase.FAILED }
        controller.play(environment, videoId, startPositionMs)
        // After play(): a load under way only holds a pause asked for during it.
        if (startPaused && !inPlayer) controller.pause()
    }
    // The choices changed (here, or on another device through the account): the video playing follows them.
    LaunchedEffect(prefs.sponsorBlock) { controller.updateSponsorBlock(environment) }
    val snackbar = remember { SnackbarHostState() }
    SkipNotices(controller, snackbar)
    CaptionNotices(controller, snackbar)
    // The history's answer can come before the video is known to be a live, where it is not applied.
    ResumedCue(snackbar, videoId, if (state.isLive) 0 else resumedAtMs)
    // Repeat one on the queue plays the same video again instead of ending.
    val repeatOne = queue?.repeat == QueueRepeat.One && queue.current
    DisposableEffect(controller, repeatOne) {
        if (repeatOne) controller.player.repeatMode = Player.REPEAT_MODE_ONE
        onDispose { if (repeatOne) controller.player.repeatMode = Player.REPEAT_MODE_OFF }
    }
    LeaveBehaviour(prefs.backgroundPlay, activity, hold = controller::holdPlayback) { controller.player.pause() }

    // Resting open: the page the viewer watches on. Everything that belongs to watching (orientation, bars, wake lock,
    // picture in picture) follows this, not the moving sheet, so a drag that is let go back does not flicker any of it.
    val expanded by remember { derivedStateOf { sheet.position == PlayerPosition.Expanded } }
    val settledOpen by remember { derivedStateOf { sheet.position == PlayerPosition.Expanded && sheet.progress >= 1f } }

    // On a tablet the landscape window is the watch page with the details beside the video; only the button makes it full screen.
    val sidePane = rememberSidePane()
    val columns = rememberColumnPane()
    val landscape = rememberPhoneSideways(activity)
    val inPip = rememberPictureInPictureMode(activity)
    PipDismissEffect(activity) { controller.pauseAndDropSession() }
    CountdownOnThePage(controller, activity, sheet, upNext, inPip)
    val policy = remember { FullscreenPolicy() }
    // The policy is plain state; this makes the screen read it again whenever it changes.
    var request by remember { mutableStateOf(policy.request) }
    fun sync() { request = policy.request }
    val fullscreen = request.let { policy.isFullscreen(landscape) } && expanded

    BackHandler(enabled = fullscreen && !inPip) {
        policy.back(landscape)
        sync()
    }
    // Back on the open page shrinks it to the bar.
    PredictiveBackHandler(enabled = expanded && !fullscreen && !inPip) { events ->
        try {
            events.collect { sheet.peekBack(it.progress) }
            scope.launch { sheet.minimize() }
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            scope.launch { sheet.expand() }
            throw e
        }
    }
    LaunchedEffect(expanded) {
        if (!expanded) {
            policy.onMinimised()
            sync()
        }
    }
    OrientationFollows(request, activity)
    SensorToPolicy(policy, ::sync)
    LaunchedEffect(landscape) {
        if (!landscape) {
            policy.onPortraitConfig()
            sync()
        }
    }

    ImmersiveWhile(fullscreen || inPip, activity)

    // The video ratio and auto-enter keep picture in picture seamless while something plays; a minimised player is not a candidate.
    var videoBounds by remember { mutableStateOf<android.graphics.Rect?>(null) }
    // A video still loading counts: the viewer who leaves then must get the window as well, not a video that starts unseen.
    val pipActive = (state.phase == Phase.LOADING && !controller.pausedWhileLoading) || (state.phase == Phase.READY && snapshot.playWhenReady && !snapshot.ended)
    val pipNow = { pipDecision(pipActive, prefs.pictureInPicture, activity?.let { pipPermitted(it) } == true, prefs.backgroundPlay) == PipDecision.EnterPip }
    LaunchedEffect(pipActive, snapshot.videoAspect, activity, prefs.pictureInPicture, prefs.backgroundPlay, videoBounds) {
        activity?.let { runCatching { it.setPictureInPictureParams(pipParams(snapshot.videoAspect, autoEnter = pipNow(), sourceRect = videoBounds)) } }
    }
    // Auto-enter covers the gesture to the home screen; the quick switch and the recents screen need the window asked for as the viewer leaves.
    PipOnLeaveEffect(activity, pipNow, snapshot.videoAspect, videoBounds)
    KeepScreenOn(snapshot.isPlaying && expanded)

    DisposableEffect(controller) {
        onDispose {
            // A rotation or a picture in picture resize recomposes; only the player going away stops the video.
            if (activity?.isChangingConfigurations != true && activity?.isInPictureInPictureMode != true) {
                activity?.let { runCatching { it.setPictureInPictureParams(PictureInPictureParams.Builder().setAutoEnterEnabled(false).build()) } }
                controller.stop()
            }
        }
    }

    val videoAspect = snapshot.videoAspect
    val actions = remember(controller, activity, landscape, vertical, videoAspect, prefs.pictureInPicture, onShareAtTime, onPlayOnTv, sheet, onAutoplayChanged != null) {
        PlayerActions(
            onQuality = controller::selectQuality,
            onCaptionsOn = controller::setCaptionsOn,
            onCaptionTrack = controller::selectCaptionTrack,
            onFullscreen = {
                policy.toggle(landscape, vertical)
                sync()
            },
            onEnterFullscreen = {
                policy.enterFullscreen(landscape, vertical)
                sync()
            },
            onExitFullscreen = {
                policy.exitFullscreen(landscape)
                sync()
            },
            onUpNext = controller::autoplayNow,
            onUpNextCancel = controller::cancelAutoplay,
            onHold = controller::holdSpeed,
            onPictureInPicture = activity?.takeIf { prefs.pictureInPicture }?.let { a -> { runCatching { a.enterPictureInPictureMode(pipParams(videoAspect, autoEnter = true)) } } },
            onRetry = controller::retry,
            onBack = { scope.launch { sheet.minimize() } },
            onShareAtTime = onShareAtTime,
            onPlayOnTv = onPlayOnTv,
            onSleep = controller::setSleep,
            onAutoplay = onAutoplayChanged?.let { changed -> { on -> controller.setAutoplay(on); changed(on) } },
        )
    }

    val bright by remember { derivedStateOf { sheet.progress > 0.5f } }
    DarkStatusBar(activity, bright)
    PlayerSheet(
        state = sheet,
        dock = dock,
        videoAspect = snapshot.videoAspect,
        full = fullscreen || inPip,
        onClose = onClose,
        modifier = modifier,
        sidePane = sidePane,
        columns = columns,
        miniBar = {
            // The title the page already knows stands in until the player has one: the bar is never left with no words.
            MiniPlayerBar(controller.player, named(state, fallbackTitle, fallbackAuthor), onClose, queued = queue?.upNext?.size ?: 0, onRetry = controller::retry)
        },
        below = below,
    ) {
        Box(Modifier.fillMaxSize()) {
            PlayerContent(
                player = controller.player,
                state = state,
                captions = captions,
                actions = actions,
                fullscreen = fullscreen,
                inPictureInPicture = inPip,
                captionStyle = prefs.captionStyle,
                upNext = upNext,
                nextUp = nextUp,
                sleep = sleep,
                autoplay = autoplay,
                queue = queue,
                queueRequest = queueRequest,
                endSuggestions = endSuggestions,
                frames = frames,
                interactive = settledOpen,
                chromeAlpha = { ((sheet.progress - 0.6f) / 0.4f).coerceIn(0f, 1f) },
                // The window the video fills at rest: the picture in picture window opens from it, not from the whole screen.
                modifier = Modifier.fillMaxSize().onGloballyPositioned { c ->
                    if (settledOpen && !inPip) {
                        val b = c.boundsInWindow()
                        val r = android.graphics.Rect(b.left.toInt(), b.top.toInt(), b.right.toInt(), b.bottom.toInt())
                        if (!r.isEmpty && r != videoBounds) videoBounds = r
                    }
                },
            )
            if (!inPip && settledOpen) {
                // Both sit above the seek bar, the notice at the start and the Skip button at the end.
                NoticeHost(snackbar, Modifier.align(Alignment.BottomCenter), bottomInset = PLAYER_NOTICE_INSET)
                SkipButton(controller, Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = PLAYER_NOTICE_INSET + 12.dp))
            }
        }
    }
}

/**
 * Portrait: the video at the top, under the status bar, in a 16:9 box (a taller one for vertical video), and [below] (the watch details) under
 * it. Full screen and picture in picture: the video fills the window and [below] is gone; the
 * video itself is fitted inside whatever it is given, never stretched.
 */
@Composable
fun PlayerLayout(
    fullscreen: Boolean,
    inPictureInPicture: Boolean,
    modifier: Modifier = Modifier,
    /** Width over height of the video once known; sets the shape of the box above the details. */
    videoAspect: Float? = null,
    below: @Composable ColumnScope.() -> Unit = {},
    video: @Composable (Modifier) -> Unit,
) {
    val full = fullscreen || inPictureInPicture
    Column(modifier) {
        Box(if (full) Modifier.fillMaxSize() else Modifier.fillMaxWidth().background(Color.Black).statusBarsPadding()) {
            video(if (full) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(inlineAspect(videoAspect)))
        }
        if (!full) below()
    }
}

internal val PLAYER_NOTICE_INSET = 48.dp

/** "Skip sponsor": offered for as long as the playhead is inside a segment whose category is set to show the button. */
@Composable
private fun SkipButton(controller: PlaybackController, modifier: Modifier = Modifier) {
    val segment by controller.skipOffer.collectAsState()
    val resources = androidx.compose.ui.platform.LocalResources.current
    segment?.let { s -> SkipSegmentButton(resources.getString(R.string.sponsorblock_skip, categoryLabel(resources, s.category)), { controller.skipTo(s.endMs + 1_000) }, modifier) }
}

@Composable
internal fun SkipSegmentButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    FilledTonalButton(onClick = onClick, modifier = modifier.testTag("skip-segment")) { Text(label, maxLines = 1) }
}

/** The toast "Resumed at 3:21" for a video that started where the history left it; nothing for a start from the beginning. */
@Composable
internal fun ResumedCue(snackbar: SnackbarHostState, videoId: String, resumedAtMs: Long) {
    val resources = androidx.compose.ui.platform.LocalResources.current
    LaunchedEffect(videoId, resumedAtMs) {
        if (resumedAtMs > 0) {
            snackbar.notice(resources.getString(R.string.resumed_at, formatClock(resumedAtMs)))
        }
    }
}

/** Tells the viewer what SponsorBlock skipped, with Undo. */
@Composable
private fun SkipNotices(controller: PlaybackController, snackbar: SnackbarHostState) {
    val resources = androidx.compose.ui.platform.LocalResources.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(controller) {
        controller.notices.collect { n ->
            scope.launch {
                val label = categoryLabel(resources, n.category)
                if (snackbar.notice(resources.getString(R.string.sponsorblock_skipped, label), resources.getString(R.string.sponsorblock_undo))) controller.undoSkip()
            }
        }
    }
}

internal fun categoryLabel(resources: android.content.res.Resources, category: String): String = sponsorCategoryName(resources, category)

/**
 * The countdown to the next video belongs to the open page in front of the viewer. With the bar, in picture in picture or
 * with the app left, nothing is there to show or cancel it: what comes next starts at once.
 */
@Composable
private fun CountdownOnThePage(controller: PlaybackController, activity: Activity?, sheet: PlayerSheetState, upNext: Boolean, inPip: Boolean) {
    val owner = LocalLifecycleOwner.current
    DisposableEffect(controller, activity, sheet, owner) {
        // Read when the video ends: with the app stopped nothing recomposes to keep a flag up to date.
        controller.countdownShown = {
            owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) && sheet.position == PlayerPosition.Expanded &&
                activity?.isInPictureInPictureMode != true
        }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && activity?.isChangingConfigurations != true) controller.autoplayNow()
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            controller.countdownShown = { true }
        }
    }
    val away = sheet.position != PlayerPosition.Expanded || inPip
    LaunchedEffect(upNext, away) { if (upNext && away) controller.autoplayNow() }
}

/** Says that the captions could not be read. */
@Composable
private fun CaptionNotices(controller: PlaybackController, snackbar: SnackbarHostState) {
    val message = androidx.compose.ui.res.stringResource(R.string.captions_failed)
    LaunchedEffect(controller, message) { controller.captionsFailed.collect { snackbar.notice(message) } }
}

/**
 * With background play off, leaving the app (not into picture in picture, not a rotation) pauses the video; so does
 * turning the screen off over picture in picture, whose window nobody sees then.
 */
@Composable
internal fun LeaveBehaviour(backgroundPlay: Boolean, activity: Activity?, hold: (Boolean) -> Unit = {}, pause: () -> Unit) {
    val owner = LocalLifecycleOwner.current
    val current by rememberUpdatedState(pause)
    val holding by rememberUpdatedState(hold)
    DisposableEffect(owner, backgroundPlay, activity) {
        val observer = LifecycleEventObserver { _, event ->
            fun seen() = activity?.isInPictureInPictureMode == true && activity.getSystemService(PowerManager::class.java)?.isInteractive != false
            if (event == Lifecycle.Event.ON_STOP && !backgroundPlay && !seen() && activity?.isChangingConfigurations != true) {
                // A load that ends while the app is away must not start playing unseen: it waits for the viewer to come back.
                holding(true)
                current()
            }
            if (event == Lifecycle.Event.ON_START) holding(false)
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
}

/** The window's shape is the video's, within the limits Android allows (2.39:1 to 1:2.39). */
internal fun pipRatio(videoAspect: Float?): Rational {
    val a = (videoAspect ?: (16f / 9)).coerceIn(1f / 2.39f, 2.39f)
    return Rational((a * 1000).toInt(), 1000)
}

/** The state the bar names: the player's own title and channel, or the page's where the player has none. */
internal fun named(state: PlayerUiState, title: String?, author: String?): PlayerUiState =
    state.copy(
        title = state.title?.takeIf { it.isNotBlank() } ?: title,
        author = state.author?.takeIf { it.isNotBlank() } ?: author,
    )

internal fun pipParams(videoAspect: Float?, autoEnter: Boolean, sourceRect: android.graphics.Rect? = null): PictureInPictureParams =
    PictureInPictureParams.Builder()
        .setAspectRatio(pipRatio(videoAspect))
        .setAutoEnterEnabled(autoEnter)
        .setSeamlessResizeEnabled(true)
        .also { b -> sourceRect?.let { b.setSourceRectHint(it) } }
        .build()

@Composable
fun rememberPictureInPictureMode(activity: Activity?): Boolean {
    var inPip by remember { mutableStateOf(activity?.isInPictureInPictureMode == true) }
    DisposableEffect(activity) {
        val component = activity as? ComponentActivity
        val listener = Consumer<PictureInPictureModeChangedInfo> { inPip = it.isInPictureInPictureMode }
        component?.addOnPictureInPictureModeChangedListener(listener)
        onDispose { component?.removeOnPictureInPictureModeChangedListener(listener) }
    }
    return inPip
}

/** The screen stays lit while the video plays, and times out normally when it is paused. */
@Composable
private fun KeepScreenOn(playing: Boolean) {
    val view = LocalView.current
    DisposableEffect(playing, view) {
        view.keepScreenOn = playing
        onDispose { view.keepScreenOn = false }
    }
}

/** The status bar sits over the black video: light icons while the player is on screen. */
@Composable
fun DarkStatusBar(activity: Activity?, active: Boolean) {
    val view = LocalView.current
    // The app's theme, which can differ from the phone's. A change of it sets the bar anew: ask again after it.
    val dark = LocalDarkTheme.current ?: androidx.compose.foundation.isSystemInDarkTheme()
    val appDark by rememberUpdatedState(dark)
    // Under a screen laid over the app the player is not drawn: the bar is that screen's.
    val shown = active && !LocalCovered.current
    // The activity sets the bar anew after every change of its size too (picture in picture, a rotation).
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    DisposableEffect(activity, shown, dark, configuration) {
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val claim = Any()
        if (shown && window != null) {
            controller?.isAppearanceLightStatusBars = false
            darkBarClaims.getOrPut(window) { mutableSetOf() } += claim
        }
        // Back to what the theme asks for, read when it is given back, once no other player holds the bar: one that
        // fades out goes after the one that took its place has come.
        onDispose {
            val left = window?.let { darkBarClaims[it] }
            if (left != null && left.remove(claim) && left.isEmpty()) {
                darkBarClaims.remove(window)
                controller?.isAppearanceLightStatusBars = !appDark
            }
        }
    }
}

/** Who holds the status bar of each window dark. Used on the main thread only. */
private val darkBarClaims = java.util.WeakHashMap<android.view.Window, MutableSet<Any>>()

/** Asks the activity for the orientation the policy wants, and gives it back when the screen is left. */
@Composable
private fun OrientationFollows(request: OrientationRequest, activity: Activity?) {
    LaunchedEffect(request, activity) {
        activity?.requestedOrientation = when (request) {
            OrientationRequest.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            OrientationRequest.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            OrientationRequest.FREE, OrientationRequest.VERTICAL_VIDEO -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
    DisposableEffect(activity) {
        onDispose { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }
}

/** Feeds the device's tilt to the policy: turning the phone upright leaves a forced full screen. */
@Composable
private fun SensorToPolicy(policy: FullscreenPolicy, onChanged: () -> Unit) {
    val context = LocalContext.current
    DisposableEffect(context) {
        val listener = object : OrientationEventListener(context) {
            override fun onOrientationChanged(orientation: Int) {
                policy.onSensor(orientation)
                onChanged()
            }
        }
        if (listener.canDetectOrientation()) listener.enable()
        onDispose { listener.disable() }
    }
}

/** Hides the system bars while [immersive] holds, and lets the video use the notch's side while it does. */
@Composable
private fun ImmersiveWhile(immersive: Boolean, activity: Activity?) {
    val view = LocalView.current
    DisposableEffect(immersive, activity) {
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        if (immersive && controller != null) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
            window.attributes = window.attributes.also { it.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
        }
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
            if (immersive && window != null) {
                window.attributes = window.attributes.also { it.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT }
            }
        }
    }
}
