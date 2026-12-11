package it.micheledg.materialious.player.ui

import android.app.Activity
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * Tells a picture-in-picture window the viewer closed (dragged to the X) from one they opened again.
 * Both end with the mode change to "not in picture in picture"; what differs is the activity: opening it again resumes it,
 * closing the window stops it. So a mode change while the activity is not started is a dismissal, and so is a stop that
 * follows a mode change before any resume (the system may deliver them in either order).
 */
internal class PipDismissDetector(private val onDismissed: () -> Unit) {
    private var left = false

    fun onModeChanged(inPictureInPicture: Boolean, state: Lifecycle.State) {
        if (inPictureInPicture) { left = false; return }
        if (!state.isAtLeast(Lifecycle.State.STARTED)) { left = false; onDismissed() } else left = true
    }

    fun onLifecycle(event: Lifecycle.Event) {
        when (event) {
            Lifecycle.Event.ON_RESUME -> left = false
            Lifecycle.Event.ON_STOP -> if (left) { left = false; onDismissed() }
            else -> Unit
        }
    }
}

/** Calls [onDismissed] when the viewer closes the picture-in-picture window. */
@Composable
internal fun PipDismissEffect(activity: Activity?, onDismissed: () -> Unit) {
    val owner = LocalLifecycleOwner.current
    val current by rememberUpdatedState(onDismissed)
    DisposableEffect(activity, owner) {
        val detector = PipDismissDetector { current() }
        val component = activity as? ComponentActivity
        val listener = Consumer<PictureInPictureModeChangedInfo> { detector.onModeChanged(it.isInPictureInPictureMode, owner.lifecycle.currentState) }
        val observer = LifecycleEventObserver { _, event -> detector.onLifecycle(event) }
        component?.addOnPictureInPictureModeChangedListener(listener)
        owner.lifecycle.addObserver(observer)
        onDispose {
            component?.removeOnPictureInPictureModeChangedListener(listener)
            owner.lifecycle.removeObserver(observer)
        }
    }
}
