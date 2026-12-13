package it.micheledg.materialious.player.service

import android.app.PendingIntent
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import it.micheledg.materialious.player.PlaybackController

/**
 * Keeps playback alive with the screen off or the app in the background, and gives it the media notification, the card in the
 * quick settings and the lock-screen controls. The player itself belongs to [PlaybackController]. The session is added to the
 * service by hand: the service is started, not bound, so no controller would otherwise make it show anything.
 */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private var added = false
    private val main = Handler(Looper.getMainLooper())
    private val follow: (Boolean) -> Unit = { yielded -> main.post { show(!yielded) } }

    override fun onCreate() {
        super.onCreate()
        val launch = packageManager.getLaunchIntentForPackage(packageName)?.apply {
            // The card opens the app where it is: the watch page it left.
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val builder = MediaSession.Builder(this, PlaybackController.get(this).sessionPlayer).setId("materialious")
        if (launch != null) {
            builder.setSessionActivity(PendingIntent.getActivity(this, 0, launch, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        }
        session = builder.build()
        LocalSessionGate.listen(follow)
        show(!LocalSessionGate.yielded)
    }

    /** Adds the session (the card appears) or withdraws it (a Cast session has the controls). */
    private fun show(visible: Boolean) {
        val s = session ?: return
        if (visible && !added) { addSession(s); added = true }
        if (!visible && added) { removeSession(s); added = false }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Swiping the app away ends playback unless it is audibly playing.
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        LocalSessionGate.unlisten(follow)
        main.removeCallbacksAndMessages(null)
        session?.let { if (added) removeSession(it); it.release() }
        session = null
        added = false
        super.onDestroy()
    }
}
