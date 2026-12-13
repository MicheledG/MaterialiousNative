package it.micheledg.materialious.app.data

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.media3.common.Player
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import java.util.concurrent.CopyOnWriteArraySet

/**
 * The player of the Cast session in use, shared with [CastSessionService] (a service cannot be handed an object, and
 * both live in this process). Set when a session starts, null when it ends; always on the main thread.
 */
object CastSessionHost {
    private val listeners = CopyOnWriteArraySet<(Player?) -> Unit>()

    @Volatile
    var player: Player? = null
        private set

    fun set(player: Player?) {
        this.player = player
        it.micheledg.materialious.player.service.LocalSessionGate.yieldTo(player != null)
        listeners.forEach { it(player) }
    }

    internal fun listen(listener: (Player?) -> Unit) { listeners.add(listener) }
    internal fun unlisten(listener: (Player?) -> Unit) { listeners.remove(listener) }

    /** Starts the service that shows the media notification for [player]; the service stops itself when the session ends. */
    fun begin(context: Context, player: Player) {
        set(player)
        runCatching { context.startService(Intent(context, CastSessionService::class.java)) }
    }

    fun end() = set(null)
}

/**
 * The media notification and the lock-screen controls of a Cast session: a media session bound to the CastPlayer, so
 * play, pause, seek and the next video are on the shade and the lock screen while the video plays on the TV. It is a
 * second session beside the one of [it.micheledg.materialious.player.service.PlaybackService]; only one of the two plays.
 */
class CastSessionService : MediaSessionService() {
    private var session: MediaSession? = null
    private val main = Handler(Looper.getMainLooper())
    private val follow: (Player?) -> Unit = { player -> main.post { bind(player) } }

    override fun onCreate() {
        super.onCreate()
        CastSessionHost.listen(follow)
        bind(CastSessionHost.player)
    }

    private fun bind(player: Player?) {
        session?.let { removeSession(it); it.release() }
        session = null
        if (player == null) { stopSelf(); return }
        val builder = MediaSession.Builder(this, player).setId("cast")
        packageManager.getLaunchIntentForPackage(packageName)?.let {
            builder.setSessionActivity(PendingIntent.getActivity(this, 1, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        }
        session = builder.build().also { addSession(it) }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Swiping the app away leaves the TV playing; the controls stay while the Cast session lasts.
        if (CastSessionHost.player == null) stopSelf()
    }

    override fun onDestroy() {
        CastSessionHost.unlisten(follow)
        main.removeCallbacksAndMessages(null)
        session?.let { removeSession(it); it.release() }
        session = null
        super.onDestroy()
    }
}
