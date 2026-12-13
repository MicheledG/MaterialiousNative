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
}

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

/** A sleeping screen is not the viewer leaving the app, and a window already in picture in picture has nothing to enter. */
internal fun shouldEnterPip(wanted: Boolean, inPip: Boolean, interactive: Boolean): Boolean = wanted && !inPip && interactive

/** Asks for the picture-in-picture window when the viewer leaves the app while [wanted] holds (a video is playing and the setting is on). */
@Composable
internal fun PipOnLeaveEffect(activity: Activity?, wanted: Boolean, aspect: Float?, bounds: android.graphics.Rect?) {
    val wantedNow by rememberUpdatedState(wanted)
    val aspectNow by rememberUpdatedState(aspect)
    val boundsNow by rememberUpdatedState(bounds)
    DisposableEffect(activity) {
        val component = activity as? ComponentActivity
        val notifier = activity as? TopResumedNotifier
        val signal = pipSignal(Build.VERSION.SDK_INT, notifier != null)
        val listener = Runnable {
            val interactive = (activity?.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isInteractive != false
            val enter = shouldEnterPip(wantedNow, activity?.isInPictureInPictureMode == true, interactive)
            android.util.Log.i("MatPlayer", "leave signal=$signal enter=$enter")
            if (enter) {
                runCatching { activity?.enterPictureInPictureMode(pipParams(aspectNow, autoEnter = true, sourceRect = boundsNow)) }
                    .onSuccess { android.util.Log.i("MatPlayer", "entered pip: $it") }
                    .onFailure { android.util.Log.w("MatPlayer", "pip refused: ${it.message}") }
            }
        }
        when (signal) {
            PipSignal.TopResumedLost -> notifier?.addOnTopResumedLostListener(listener)
            PipSignal.UserLeaveHint -> component?.addOnUserLeaveHintListener(listener)
        }
        onDispose {
            notifier?.removeOnTopResumedLostListener(listener)
            component?.removeOnUserLeaveHintListener(listener)
        }
    }
}
