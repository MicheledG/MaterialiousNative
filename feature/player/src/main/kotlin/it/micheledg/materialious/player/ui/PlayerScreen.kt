package it.micheledg.materialious.player.ui

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.util.Rational
import android.view.OrientationEventListener
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
import it.micheledg.materialious.player.PlayerEnvironment

/**
 * The player of a video: plays [videoId] through the app's one [PlaybackController], shows the
 * controls, goes to full screen in landscape, enters picture in picture, and keeps playing in the
 * background through the media session service. Leaving the composition (back) stops playback; the
 * app going to the background does not.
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
    modifier: Modifier = Modifier,
    startPositionMs: Long = 0,
    onBack: (() -> Unit)? = null,
    below: @Composable ColumnScope.() -> Unit = {},
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val controller = remember { PlaybackController.get(context) }
    val state by controller.state.collectAsState()
    val captions by controller.captions.collectAsState()
    val snapshot by rememberPlayerSnapshot(controller.player)

    LaunchedEffect(videoId) { controller.play(environment, videoId, startPositionMs) }

    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val inPip = rememberPictureInPictureMode(activity)
    val policy = remember { FullscreenPolicy() }
    // The policy is plain state; this makes the screen read it again whenever it changes.
    var request by remember { mutableStateOf(policy.request) }
    fun sync() { request = policy.request }
    val fullscreen = request.let { policy.isFullscreen(landscape) }

    BackHandler(enabled = fullscreen && !inPip) {
        policy.back(landscape)
        sync()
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

    // The video ratio and auto-enter keep picture in picture seamless while something plays.
    LaunchedEffect(snapshot.isPlaying, activity) {
        activity?.let { runCatching { it.setPictureInPictureParams(pipParams(autoEnter = snapshot.isPlaying)) } }
    }

    DisposableEffect(controller) {
        onDispose {
            // A rotation or a picture in picture resize recomposes; only leaving the screen stops the video.
            if (activity?.isChangingConfigurations != true && activity?.isInPictureInPictureMode != true) controller.stop()
        }
    }

    val actions = remember(controller, activity, landscape) {
        PlayerActions(
            onQuality = controller::selectQuality,
            onCaptionsOn = controller::setCaptionsOn,
            onCaptionTrack = controller::selectCaptionTrack,
            onFullscreen = {
                policy.toggle(landscape)
                sync()
            },
            onPictureInPicture = activity?.let { a -> { runCatching { a.enterPictureInPictureMode(pipParams(autoEnter = true)) } } },
            onRetry = controller::retry,
            onBack = onBack,
        )
    }

    DarkStatusBar(activity)
    PlayerLayout(fullscreen = fullscreen, inPictureInPicture = inPip, modifier = modifier, below = below) { videoModifier ->
        PlayerContent(
            player = controller.player,
            state = state,
            captions = captions,
            actions = actions,
            fullscreen = fullscreen,
            inPictureInPicture = inPip,
            modifier = videoModifier,
        )
    }
}

/**
 * Portrait: a 16:9 video at the top, under the status bar, and [below] (the watch details) under
 * it. Full screen and picture in picture: the video fills the window and [below] is gone; the
 * video itself is fitted inside whatever it is given, never stretched.
 */
@Composable
fun PlayerLayout(
    fullscreen: Boolean,
    inPictureInPicture: Boolean,
    modifier: Modifier = Modifier,
    below: @Composable ColumnScope.() -> Unit = {},
    video: @Composable (Modifier) -> Unit,
) {
    val full = fullscreen || inPictureInPicture
    Column(modifier) {
        Box(if (full) Modifier.fillMaxSize() else Modifier.fillMaxWidth().background(Color.Black).statusBarsPadding()) {
            video(if (full) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(16f / 9f))
        }
        if (!full) below()
    }
}

private fun pipParams(autoEnter: Boolean): PictureInPictureParams =
    PictureInPictureParams.Builder()
        .setAspectRatio(Rational(16, 9))
        .setAutoEnterEnabled(autoEnter)
        .setSeamlessResizeEnabled(false)
        .build()

@Composable
private fun rememberPictureInPictureMode(activity: Activity?): Boolean {
    var inPip by remember { mutableStateOf(activity?.isInPictureInPictureMode == true) }
    DisposableEffect(activity) {
        val component = activity as? ComponentActivity
        val listener = Consumer<PictureInPictureModeChangedInfo> { inPip = it.isInPictureInPictureMode }
        component?.addOnPictureInPictureModeChangedListener(listener)
        onDispose { component?.removeOnPictureInPictureModeChangedListener(listener) }
    }
    return inPip
}

/** The status bar sits over the black video: light icons while the player is on screen. */
@Composable
private fun DarkStatusBar(activity: Activity?) {
    val view = LocalView.current
    DisposableEffect(activity) {
        val controller = activity?.window?.let { WindowCompat.getInsetsController(it, view) }
        val before = controller?.isAppearanceLightStatusBars
        controller?.isAppearanceLightStatusBars = false
        onDispose { if (before != null) controller.isAppearanceLightStatusBars = before }
    }
}

/** Asks the activity for the orientation the policy wants, and gives it back when the screen is left. */
@Composable
private fun OrientationFollows(request: OrientationRequest, activity: Activity?) {
    LaunchedEffect(request, activity) {
        activity?.requestedOrientation = when (request) {
            OrientationRequest.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            OrientationRequest.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            OrientationRequest.FREE -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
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
