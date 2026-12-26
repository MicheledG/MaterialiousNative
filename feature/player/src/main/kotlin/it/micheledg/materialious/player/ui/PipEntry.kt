package it.micheledg.materialious.player.ui

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.PowerManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState

/**
 * An activity that reports the moment it stops being the one on top, which on Android 12 and later is the only point where a
 * window can still be asked to enter picture in picture for a quick switch or a recents pick.
 */
interface TopResumedNotifier {
    fun addOnTopResumedLostListener(listener: Runnable)
    fun removeOnTopResumedLostListener(listener: Runnable)

    /** The [android.os.SystemClock.uptimeMillis] of the last activity or permission dialog this app put on top of itself, or null. */
    fun lastOwnLaunchUptime(): Long?

    /** Opens the window when there is a video for it, true when it does: what the last Back asks before leaving. */
    var enterPip: (() -> Boolean)?
}

/** An app's own dialog or activity (permission prompt, share sheet, browser) taking the top within this long is not the viewer leaving. */
internal const val OWN_LAUNCH_WINDOW_MS = 1500L

/** Which activity signal asks for the picture-in-picture window. */
internal enum class PipSignal { TopResumedLost, UserLeaveHint }

/**
 * From Android 12 the system enters the window itself only when the viewer goes home. On a quick switch along the gesture bar and
 * on a pick from recents the activity is already pausing by the time it hears the leave hint, and a pausing activity is refused
 * the window. It is still resumed when it stops being the top activity, so that is when it asks. Before Android 12 the leave
 * hint is the signal.
 */
internal fun pipSignal(sdk: Int, notifier: Boolean): PipSignal =
    if (sdk >= Build.VERSION_CODES.S && notifier) PipSignal.TopResumedLost else PipSignal.UserLeaveHint

/**
 * A sleeping screen, a split-screen focus change and the app's own launches (permission prompt, share sheet, browser, account chooser)
 * are not the viewer leaving the app, and a window already in picture in picture has nothing to enter.
 */
internal fun shouldEnterPip(
    wanted: Boolean,
    inPip: Boolean,
    interactive: Boolean,
    multiWindow: Boolean = false,
    sinceOwnLaunchMs: Long? = null,
): Boolean = wanted && !inPip && interactive && !multiWindow && (sinceOwnLaunchMs == null || sinceOwnLaunchMs > OWN_LAUNCH_WINDOW_MS)

/** What leaving the app does to a video that is on its way to playing. */
internal enum class PipDecision { EnterPip, BackgroundAudio, Pause, Nothing }

/**
 * The one rule for leaving the app. [active] is a video that is loading, buffering or playing (the play intent, not the frame
 * on screen: a load the viewer leaves is exactly the case to cover). A paused or ended video has nothing to protect. An active
 * one enters the window when the setting and the system's permission allow and the audio is not all there is; otherwise it keeps
 * playing as audio under the notification, or pauses when background play is off. Playback never goes on unseen and unannounced.
 */
internal fun pipDecision(
    active: Boolean,
    pipSetting: Boolean,
    pipPermitted: Boolean,
    backgroundPlay: Boolean,
    audioOnly: Boolean = false,
): PipDecision = when {
    !active -> PipDecision.Nothing
    pipSetting && pipPermitted && !audioOnly -> PipDecision.EnterPip
    backgroundPlay -> PipDecision.BackgroundAudio
    else -> PipDecision.Pause
}

/** Whether the system lets this app open a picture-in-picture window: the device feature and the viewer's per-app switch. */
internal fun pipPermitted(context: Context): Boolean {
    if (!context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)) return false
    val ops = context.getSystemService(Context.APP_OPS_SERVICE) as? android.app.AppOpsManager ?: return true
    return runCatching {
        ops.unsafeCheckOpNoThrow(android.app.AppOpsManager.OPSTR_PICTURE_IN_PICTURE, android.os.Process.myUid(), context.packageName) ==
            android.app.AppOpsManager.MODE_ALLOWED
    }.getOrDefault(true)
}

/** Asks for the picture-in-picture window when the viewer leaves the app while [wanted] holds (a video is loading or playing, the setting is on and the system allows it). */
@Composable
internal fun PipOnLeaveEffect(activity: Activity?, wanted: () -> Boolean, aspect: Float?, bounds: android.graphics.Rect?) {
    val wantedNow by rememberUpdatedState(wanted)
    val aspectNow by rememberUpdatedState(aspect)
    val boundsNow by rememberUpdatedState(bounds)
    DisposableEffect(activity) {
        val component = activity as? ComponentActivity
        val notifier = activity as? TopResumedNotifier
        val signal = pipSignal(Build.VERSION.SDK_INT, notifier != null)
        fun enter(): Boolean {
            val interactive = (activity?.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isInteractive != false
            val ownLaunch = notifier?.lastOwnLaunchUptime()?.let { android.os.SystemClock.uptimeMillis() - it }
            val enter = shouldEnterPip(
                wantedNow(), activity?.isInPictureInPictureMode == true, interactive,
                multiWindow = activity?.isInMultiWindowMode == true, sinceOwnLaunchMs = ownLaunch,
            )
            android.util.Log.i("MatPlayer", "leave signal=$signal enter=$enter")
            return enter && runCatching { activity?.enterPictureInPictureMode(pipParams(aspectNow, autoEnter = true, sourceRect = boundsNow)) }
                .onSuccess { android.util.Log.i("MatPlayer", "entered pip: $it") }
                .onFailure { android.util.Log.w("MatPlayer", "pip refused: ${it.message}") }
                .getOrNull() == true
        }
        val listener = Runnable { enter() }
        notifier?.enterPip = ::enter
        when (signal) {
            PipSignal.TopResumedLost -> notifier?.addOnTopResumedLostListener(listener)
            PipSignal.UserLeaveHint -> component?.addOnUserLeaveHintListener(listener)
        }
        onDispose {
            notifier?.enterPip = null
            notifier?.removeOnTopResumedLostListener(listener)
            component?.removeOnUserLeaveHintListener(listener)
        }
    }
}
