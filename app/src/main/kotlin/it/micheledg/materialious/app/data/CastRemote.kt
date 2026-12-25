package it.micheledg.materialious.app.data

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.cast.CastPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import it.micheledg.materialious.network.CastMedia
import it.micheledg.materialious.player.PlaybackController
import it.micheledg.materialious.network.CastSource
import it.micheledg.materialious.network.RemoteCommand
import it.micheledg.materialious.network.RemoteQueueItem
import it.micheledg.materialious.network.RemoteState
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A Cast device found on the network. */
data class CastDevice(val id: String, val name: String)

/** Why a video did not go to a Cast device. */
enum class CastFailure { NotCastable, NotConfigured, Network, Connect }

data class CastUi(
    /** False when the Cast framework cannot start (no Play services): the list shows no devices. */
    val available: Boolean = false,
    val devices: List<CastDevice> = emptyList(),
    val connected: CastDevice? = null,
    val state: RemoteState = RemoteState(),
    val stateAt: Long = 0,
    val failure: CastFailure? = null,
    /** The device being connected to. */
    val connectingId: String? = null,
)

/** What a media item of the receiver's queue says; the video id is the item id. */
internal fun queueItemOf(item: MediaItem): RemoteQueueItem =
    RemoteQueueItem(item.mediaId, item.mediaMetadata.title?.toString(), item.mediaMetadata.artist?.toString())

/** The state of a [Player] (the CastPlayer of a session) in the remote's terms. */
fun remoteStateOf(player: Player, volume: Double, muted: Boolean): RemoteState {
    val item = player.currentMediaItem
    val status = when {
        item == null -> "idle"
        player.playbackState == Player.STATE_ENDED -> "ended"
        player.playbackState == Player.STATE_BUFFERING -> "buffering"
        player.playbackState == Player.STATE_IDLE -> "loading"
        player.playWhenReady -> "playing"
        else -> "paused"
    }
    val duration = player.duration.takeIf { it >= 0 && it != androidx.media3.common.C.TIME_UNSET } ?: 0L
    val next = player.currentMediaItemIndex + 1
    val after = (next until player.mediaItemCount).map { queueItemOf(player.getMediaItemAt(it)) }
    return RemoteState(
        videoId = item?.mediaId,
        title = item?.mediaMetadata?.title?.toString().orEmpty(),
        author = item?.mediaMetadata?.artist?.toString().orEmpty(),
        status = status,
        position = player.currentPosition.coerceAtLeast(0) / 1000.0,
        duration = duration / 1000.0,
        volume = volume,
        muted = muted,
        speed = player.playbackParameters.speed.toDouble(),
        live = player.isCurrentMediaItemLive,
        queue = after,
    )
}

/**
 * Cast devices (Chromecast and TVs with Cast built in) next to the app's own TVs: the same remote sheet lists both.
 * The Cast framework runs on the main thread. A video goes as the backend's ticketed manifest, never as the
 * app's own stream, so SABR-only videos are not castable.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class CastRemote(
    private val context: Context,
    private val coroutines: CoroutineScope,
    private val media: CastMedia,
    /** The Invidious address the profile reads videos from. */
    private val instance: () -> String,
) {
    private val main = Handler(Looper.getMainLooper())
    private val _ui = MutableStateFlow(CastUi())
    val ui: StateFlow<CastUi> = _ui

    private var castContext: CastContext? = null
    private var router: MediaRouter? = null
    private var player: CastPlayer? = null
    private var discovering = false
    private var starting = false

    private val routeCallback = object : MediaRouter.Callback() {
        override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) = refreshDevices()
        override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) = refreshDevices()
        override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) = refreshDevices()
    }

    private val sessions = object : SessionManagerListener<CastSession> {
        override fun onSessionStarted(session: CastSession, sessionId: String) = attach(session)
        override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) = attach(session)
        override fun onSessionEnded(session: CastSession, error: Int) = detach()
        override fun onSessionSuspended(session: CastSession, reason: Int) = detach()
        override fun onSessionStarting(session: CastSession) {}
        override fun onSessionStartFailed(session: CastSession, error: Int) = sessionFailed()
        override fun onSessionEnding(session: CastSession) {}
        override fun onSessionResuming(session: CastSession, sessionId: String) {}
        override fun onSessionResumeFailed(session: CastSession, error: Int) = sessionFailed()
    }

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = publish()
    }

    private val ticker = object : Runnable {
        override fun run() {
            publish()
            if (player != null) main.postDelayed(this, 1_000)
        }
    }

    /** Starts the framework. A device without Play services leaves [CastUi.available] false. */
    fun start() {
        if (castContext != null || starting) return
        starting = true
        runCatching {
            CastContext.getSharedInstance(context, Executors.newSingleThreadExecutor())
                .addOnSuccessListener { ctx ->
                    main.post {
                        castContext = ctx
                        router = MediaRouter.getInstance(context)
                        ctx.sessionManager.addSessionManagerListener(sessions, CastSession::class.java)
                        _ui.update { it.copy(available = true) }
                        ctx.sessionManager.currentCastSession?.let(::attach)
                        if (discovering) startDiscovery()
                    }
                }
                .addOnFailureListener { starting = false }
        }.onFailure { starting = false }
    }

    /** Looks for devices while the picker is open. */
    fun startDiscovery() {
        discovering = true
        val ctx = castContext ?: return
        router?.addCallback(ctx.mergedSelector ?: return, routeCallback, MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY)
        refreshDevices()
    }

    fun stopDiscovery() {
        discovering = false
        router?.removeCallback(routeCallback)
    }

    private fun refreshDevices() {
        val ctx = castContext ?: return
        val selector = ctx.mergedSelector ?: return
        val found = router?.routes.orEmpty()
            .filter { !it.isDefault && it.matchesSelector(selector) && it.isEnabled }
            .map { CastDevice(it.id, it.name) }
        _ui.update { it.copy(devices = found) }
    }

    fun connect(device: CastDevice) {
        val route = router?.routes?.firstOrNull { it.id == device.id } ?: return
        connecting(device.id)
        router?.selectRoute(route)
    }

    internal fun connecting(deviceId: String) { _ui.update { it.copy(connectingId = deviceId, failure = null) } }

    /** A session did not start: said only for a device the viewer asked for. */
    internal fun sessionFailed() {
        val asked = _ui.value.connectingId != null
        detach()
        if (asked) _ui.update { it.copy(failure = CastFailure.Connect) }
    }

    fun disconnect() {
        clearFailure()
        castContext?.sessionManager?.endCurrentSession(true)
    }

    fun clearFailure() { _ui.update { it.copy(failure = null) } }

    private fun attach(session: CastSession) {
        player?.release()
        val cast = CastPlayer(castContext!!)
        cast.addListener(playerListener)
        player = cast
        CastSessionHost.begin(context, cast)
        val device = CastDevice(session.castDevice?.deviceId.orEmpty(), session.castDevice?.friendlyName ?: "Cast")
        _ui.update { it.copy(connected = device, failure = null, connectingId = null) }
        main.removeCallbacks(ticker)
        main.post(ticker)
    }

    private fun detach() {
        main.removeCallbacks(ticker)
        CastSessionHost.end()
        player?.release()
        player = null
        _ui.update { it.copy(connected = null, state = RemoteState(), stateAt = 0, connectingId = null, failure = null) }
    }

    private fun publish() {
        val cast = player ?: return
        val session = castContext?.sessionManager?.currentCastSession
        val volume = session?.volume ?: 1.0
        val muted = session?.isMute ?: false
        val state = remoteStateOf(cast, volume, muted)
        _ui.update { it.copy(state = state, stateAt = System.currentTimeMillis()) }
    }

    /** Sends a video to the connected device; the result says why it could not go. */
    fun play(item: RemoteQueueItem, startSeconds: Double? = null, queueOnly: Boolean = false) {
        coroutines.launch {
            val source = runCatching { withContext(Dispatchers.IO) { media.source(item.videoId, instance()) } }.getOrNull()
            when (source) {
                is CastSource.Playable -> main.post { load(item, source, startSeconds, queueOnly) }
                CastSource.NotCastable -> _ui.update { it.copy(failure = CastFailure.NotCastable) }
                CastSource.NotConfigured -> _ui.update { it.copy(failure = CastFailure.NotConfigured) }
                null -> _ui.update { it.copy(failure = CastFailure.Network) }
            }
        }
    }

    private fun load(item: RemoteQueueItem, source: CastSource.Playable, startSeconds: Double?, queueOnly: Boolean) {
        val cast = player ?: return
        val mediaItem = MediaItem.Builder()
            .setMediaId(item.videoId)
            .setUri(source.manifestUrl)
            .setMimeType(MimeTypes.APPLICATION_MPD)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(item.title).setArtist(item.author).setArtworkUri(android.net.Uri.parse(artworkOf(item.videoId))).build())
            .build()
        _ui.update { it.copy(failure = null) }
        // The video plays on the TV now: the phone's own player pauses and gives its notification up, so one set of controls is left.
        if (!queueOnly || cast.mediaItemCount == 0) runCatching { PlaybackController.get(context).pauseAndDropSession() }
        if (queueOnly && cast.mediaItemCount > 0) {
            cast.addMediaItem(mediaItem)
            return
        }
        cast.setMediaItem(mediaItem, ((startSeconds ?: 0.0) * 1000).toLong())
        cast.prepare()
        cast.playWhenReady = true
    }

    private fun artworkOf(videoId: String) = "${instance().trimEnd('/')}/vi/$videoId/hqdefault.jpg"

    /** The remote's commands, on the receiver. */
    fun send(command: RemoteCommand) {
        main.post { apply(command) }
    }

    private fun apply(command: RemoteCommand) {
        val cast = player ?: return
        val session = castContext?.sessionManager?.currentCastSession
        when (command) {
            RemoteCommand.Play -> cast.play()
            RemoteCommand.Pause -> cast.pause()
            is RemoteCommand.Seek -> cast.seekTo((command.seconds * 1000).toLong())
            is RemoteCommand.SeekBy -> cast.seekTo((cast.currentPosition + (command.delta * 1000).toLong()).coerceAtLeast(0))
            is RemoteCommand.Volume -> runCatching { session?.volume = command.level }
            is RemoteCommand.Mute -> runCatching { session?.isMute = command.muted }
            is RemoteCommand.Speed -> cast.playbackParameters = PlaybackParameters(command.rate.toFloat())
            RemoteCommand.Next -> cast.seekToNextMediaItem()
            RemoteCommand.Previous -> cast.seekToPreviousMediaItem()
            RemoteCommand.Stop -> disconnect()
            is RemoteCommand.Load -> play(RemoteQueueItem(command.videoId), command.startSeconds)
            is RemoteCommand.QueueAdd -> play(command.item, queueOnly = true)
            is RemoteCommand.QueueRemove -> cast.removeMediaItem(cast.currentMediaItemIndex + 1 + command.index)
            is RemoteCommand.QueuePlay -> cast.seekTo(cast.currentMediaItemIndex + 1 + command.index, 0)
            is RemoteCommand.Captions -> Unit
        }
        publish()
    }

    fun close() {
        stopDiscovery()
        castContext?.sessionManager?.removeSessionManagerListener(sessions, CastSession::class.java)
        detach()
    }
}
