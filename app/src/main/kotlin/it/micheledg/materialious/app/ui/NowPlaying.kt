package it.micheledg.materialious.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import it.micheledg.materialious.app.data.UserQueue
import it.micheledg.materialious.data.VideoRef
import it.micheledg.materialious.player.MediaSkips
import it.micheledg.materialious.player.PlayerEnvironment
import it.micheledg.materialious.player.QueueEntry
import it.micheledg.materialious.player.QueueRepeat
import it.micheledg.materialious.player.playback.LateResume
import it.micheledg.materialious.player.playback.SaveGate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** A pause this long, and another device may have moved on in the video. */
const val LONG_PAUSE_MS = 3 * 60 * 1000L

/** A look at the history answered later than this moves nothing, as for the first resume: the viewer is watching. */
const val LOOK_LIMIT_MS = LateResume.MAX_PLAYED_MS

/** A look without an answer is made again for this long after Play; then the viewer's place is the one that counts. */
const val LOOK_WINDOW_MS = 15_000L

/** What [NowPlaying] asks of the app's one player. */
interface PlayerPort {
    /** A video is about to be opened: the start-up timing starts. */
    fun begin(videoId: String) {}
    fun play(environment: PlayerEnvironment, videoId: String, startPositionMs: Long)
    /** Moves the video already open to [positionMs]; [own] is the history's move, not one the viewer asked for. */
    fun jumpTo(videoId: String, positionMs: Long, own: Boolean = false)
    /** The saved position of [videoId] is known; true when it will be, or was, applied. */
    fun resumeAt(videoId: String, positionMs: Long): Boolean
    /** Whether [videoId] is loaded and is a live: the history moves nothing in it. */
    fun isLive(videoId: String): Boolean = false
    /** Reports where the video is, before it is replaced or closed. */
    fun flushProgress()
    fun restart()
    /** Whether the player was told to play, loaded or not. */
    val playWhenReady: Boolean get() = true
    /** Whether the video plays again when it ends. */
    fun repeatOne(on: Boolean)
    var skips: MediaSkips?
    /** Counts the seeks the app did not make by itself. */
    val viewerSeeks: Int get() = 0
}

/** Where the watching of one video is written. */
interface WatchRecorder {
    val hasDetails: Boolean
    /** When the last position this one wrote was reached; 0 before the first. */
    val wroteAt: Long get() = 0
    fun known(ref: VideoRef)
    /** A history row written after [unlessNewerThan], by another device, is left alone. */
    fun onProgress(videoId: String, positionMs: Long, durationMs: Long, unlessNewerThan: Long = Long.MAX_VALUE)
    fun finish()
}

/**
 * The one owner of what plays: the open video, the playlist it came from, and what comes next (the queue made by hand,
 * then the playlist, then autoplay's suggestion). It lives outside the composables and calls the player itself, so the
 * next video starts with the screen off, in picture in picture or from the lock screen; the screen follows its state.
 * Main thread only.
 */
class NowPlaying(
    private val player: PlayerPort,
    private val userQueue: UserQueue,
    private val coroutines: CoroutineScope,
    private val readQueue: suspend (queueId: String) -> QueueData?,
    /** The video autoplay would open after [videoId]. */
    private val related: suspend (videoId: String) -> QueueEntry?,
    /** Where the history left [videoId], 0 for the beginning. */
    private val savedPosition: suspend (videoId: String) -> Long,
    private val details: suspend (videoId: String) -> VideoRef?,
    private val keepsPositions: () -> Boolean,
    /** Where the history has [videoId] if it was written after [since]; 0 when it was not, or near either end. */
    private val movedElsewhere: suspend (videoId: String, since: Long) -> Long = { _, _ -> 0L },
    private val clock: () -> Long = System::currentTimeMillis,
    private val newRecorder: (videoId: String, gate: SaveGate) -> WatchRecorder,
) {
    /** The open video, expanded or as the bar; null when there is none. */
    var target by mutableStateOf<WatchTarget?>(null)
        private set

    private var playlist by mutableStateOf<PlayQueue?>(null)

    /** The playlist being played, if any. */
    var queue: PlayQueue?
        get() = playlist
        set(value) {
            playlist = value
            read(value?.playlistId)
        }

    /** [queue]'s videos, once read. */
    var queued by mutableStateOf<QueueData?>(null)
        private set

    /** The second the history moved the open video to; 0 when it did not. */
    var resumedAtMs by mutableStateOf(0L)
        private set

    /** The open video's title and channel, once known. */
    var openDetails: VideoRef? = null
        private set

    /** What the next video is loaded with; the screen keeps it up to date. */
    var environment: PlayerEnvironment? = null

    private var recorder: WatchRecorder? = null
    /** The video was put back paused: nothing is written about it until it plays. */
    private var held = false
    private var session: Job? = null
    /** When the open video last played on, or was opened, and the viewer's seeks by then. */
    private var playedAt = 0L
    private var seeks = 0
    /** The position last reported, and whether the player was told to play then. */
    private var lastPosition = -1L
    private var wasPlaying = false
    /** The look at the history before playing on: nothing is written while it runs. */
    private var check: Job? = null
    private var lookedAt = 0L
    /** The last look while it has no answer: until then what another device wrote is not written over. */
    private var unread: Look? = null
    /** The newest position and length reported while [check] runs. */
    private var pending: Pair<Long, Long>? = null
    private var closing = false

    private class Look(val videoId: String, val since: Long, val seeks: Int)
    private var suggestion: Job? = null
    private var queueRead: Job? = null
    private var reading: String? = null
    private var readId: String? = null
    private val skips = MediaSkips(previous = ::previous, next = ::next)

    private fun read(queueId: String?) {
        if (queueId == reading) return
        reading = queueId
        queueRead?.cancel()
        if (queueId == null) return
        // The same list opened again keeps what was read while it is read anew.
        if (readId != queueId) queued = null
        queueRead = coroutines.launch {
            var data = readQueue(queueId)
            for (wait in REREAD_AFTER_MS) {
                if (data != null) break
                delay(wait)
                data = readQueue(queueId)
            }
            // Read anew without an answer: what was read before is still the list.
            if (data != null || readId != queueId) queued = data
            readId = queueId
        }
    }

    /** Waits for the playlist being read: what comes next is in it. */
    private suspend fun listRead() { if (playlist != null && list == null) queueRead?.join() }

    private val list: QueueData? get() = queued?.takeIf { playlist != null && readId == playlist?.playlistId }

    /**
     * Opens [videoId]; [keepQueue] keeps the playlist. The video already open only jumps to [startSeconds]. With a video
     * up, the player is told at once, without waiting for the screen.
     */
    fun open(videoId: String, startSeconds: Int = 0, keepQueue: Boolean = false) {
        suggestion?.cancel()
        val previous = target?.videoId
        if (!keepQueue) {
            queue = null
        } else if (previous != null && list?.indexOf(previous)?.let { it >= 0 } == true) {
            // Where the playlist was left, to go on from after a video that is not in it.
            playlist = playlist?.copy(at = previous)
        }
        userQueue.drop(videoId)
        player.skips = skips
        if (videoId == previous) {
            if (startSeconds > 0) {
                forgetLook()
                playedAt = clock()
                player.jumpTo(videoId, startSeconds * 1000L)
                // The place the viewer asked for: a later look at the history starts from it.
                seeks = player.viewerSeeks
            } else {
                lookElsewhere()
            }
            return
        }
        endSession()
        held = false
        // Set here, not by the screen: with it left, the last video's repeat would loop this one.
        player.repeatOne(playlist?.repeat == QueueRepeat.One && list?.indexOf(videoId)?.let { it >= 0 } == true)
        player.begin(videoId)
        target = WatchTarget(videoId, startSeconds)
        begin(videoId, startSeconds)
        // With nothing up, the screen starts it.
        if (previous != null) environment?.let { player.play(it, videoId, startSeconds * 1000L) }
    }

    /**
     * Puts back the video that was up when the process was killed, as the page or the bar it was, paused. [at] is the
     * playlist's video played last, for one that is not in it. The queue made by hand is not touched.
     */
    fun restore(videoId: String, playlistId: String?, at: String?, minimised: Boolean) {
        if (target != null) return
        held = true
        player.skips = skips
        player.repeatOne(false)
        player.begin(videoId)
        target = WatchTarget(videoId, paused = true, minimised = minimised)
        begin(videoId, 0)
        queue = playlistId?.let { PlayQueue(it, at = at) }
    }

    private fun begin(videoId: String, startSeconds: Int) {
        val gate = SaveGate()
        val watch = newRecorder(videoId, gate)
        recorder = watch
        openDetails = null
        resumedAtMs = 0
        playedAt = clock()
        seeks = player.viewerSeeks
        lookedAt = 0
        lastPosition = -1
        wasPlaying = false
        val resume = startSeconds <= 0 && keepsPositions()
        if (!resume) gate.settle()
        session = coroutines.launch {
            if (resume) {
                val ms = runCatching { savedPosition(videoId) }.getOrDefault(0L)
                gate.settle()
                if (ms > 0 && target?.videoId == videoId && player.resumeAt(videoId, ms)) resumedAtMs = ms
            }
            // With nobody on the watch page (screen off, picture in picture) the history still needs a title.
            delay(DETAILS_AFTER_MS)
            if (!watch.hasDetails) runCatching { details(videoId) }.getOrNull()?.let(::known)
        }
    }

    private fun forgetLook() {
        check?.cancel()
        check = null
        unread = null
        pending = null
    }

    private fun endSession() {
        // Cancelled first: the last position is written, not held for an answer nobody waits for.
        check?.cancel()
        check = null
        closing = true
        player.flushProgress()
        closing = false
        // With no player left to report, the last position held is the one.
        target?.let { writePending(it.videoId) }
        forgetLook()
        session?.cancel()
        recorder?.finish()
        recorder = null
    }

    /** The player is closed. */
    fun close() {
        suggestion?.cancel()
        if (target != null) endSession()
        target = null
        queue = null
        resumedAtMs = 0
        player.skips = null
    }

    fun dispose() {
        close()
        coroutines.cancel()
    }

    /** The screen read the open video's details. */
    fun known(ref: VideoRef) {
        if (ref.videoId != target?.videoId) return
        openDetails = ref
        if (!held) recorder?.known(ref)
    }

    fun onProgress(videoId: String, positionMs: Long, durationMs: Long) {
        if (held) {
            if (!player.playWhenReady || videoId != target?.videoId) return
            held = false
            openDetails?.let { recorder?.known(it) }
        }
        if (videoId == target?.videoId) {
            followPlayback(positionMs)
            if (check?.isActive == true) {
                pending = positionMs to durationMs
                return
            }
            pending = null
        }
        write(videoId, positionMs, durationMs)
    }

    private fun write(videoId: String, positionMs: Long, durationMs: Long) {
        // A seek made since: the viewer chose the place.
        if (unread?.let { it.seeks != player.viewerSeeks } == true) unread = null
        recorder?.onProgress(videoId, positionMs, durationMs, unread?.since ?: Long.MAX_VALUE)
    }

    private fun writePending(videoId: String) {
        val (positionMs, durationMs) = pending ?: return
        pending = null
        write(videoId, positionMs, durationMs)
    }

    private fun followPlayback(positionMs: Long) {
        val now = clock()
        val playing = player.playWhenReady
        // A failed or ended player is still told to play: only a position that moves on is playing.
        val advanced = playing && positionMs > lastPosition
        if (check?.isActive != true) unread?.let {
            if (now - lookedAt > LOOK_WINDOW_MS) unread = null else if (it.seeks == player.viewerSeeks) ask(it)
        }
        if (now - maxOf(playedAt, lookedAt) < LONG_PAUSE_MS) {
            seeks = player.viewerSeeks
        } else if (advanced || (playing && !wasPlaying)) {
            lookElsewhere()
        }
        if (advanced) playedAt = now
        lastPosition = positionMs
        wasPlaying = playing
    }

    /** Another device may have gone on with the open video: playback moves there, without waiting to play. */
    private fun lookElsewhere() {
        val videoId = target?.videoId ?: return
        val watch = recorder ?: return
        if (!keepsPositions() || player.isLive(videoId) || check?.isActive == true) return
        lookedAt = clock()
        val look = Look(videoId, maxOf(playedAt, watch.wroteAt), seeks)
        unread = look
        ask(look)
    }

    private fun ask(look: Look) {
        if (closing) return
        // What this device wrote meanwhile is not another's.
        val since = maxOf(look.since, recorder?.wroteAt ?: 0L)
        check = coroutines.launch {
            // Beside this job: a request that cannot be interrupted must not hold the writes past the limit.
            val answer = coroutines.async { runCatching { movedElsewhere(look.videoId, since) }.getOrNull() }
            val ms = try { withTimeoutOrNull(LOOK_LIMIT_MS) { answer.await() } } finally { answer.cancel() }
            if (target?.videoId != look.videoId) return@launch
            if (ms != null) unread = null
            if (ms != null && ms > 0 && player.viewerSeeks == look.seeks) {
                player.jumpTo(look.videoId, ms, own = true)
                resumedAtMs = ms
                // What was held is the place left behind.
                pending = null
            }
            writePending(look.videoId)
        }
    }

    private fun listNext() = target?.let { list?.next(it.videoId, playlist) }

    /** True when something chosen by the viewer follows: it plays on whatever the autoplay switch says. */
    fun playsOn(): Boolean = userQueue.items.value.isNotEmpty() || listNext() != null

    /** What [next] would open, for the countdown. */
    suspend fun nextUp(): QueueEntry? {
        userQueue.items.value.firstOrNull()?.let { return QueueEntry(it.videoId, it.title, it.author) }
        listRead()
        return listNext()?.let { QueueEntry(it.videoId, it.title, it.author) } ?: target?.let { related(it.videoId) }
    }

    /** The end of the video, or Next: the queue made by hand, then the playlist, then autoplay's suggestion. */
    fun next() {
        val current = target?.videoId ?: return
        val chosen = userQueue.pop()?.videoId ?: listNext()?.videoId
        if (chosen != null) {
            // Queued while it was playing: it plays again.
            if (chosen == current) player.restart() else open(chosen, keepQueue = true)
            return
        }
        // A second press while the suggestion is being asked for is the same request.
        if (suggestion?.isActive == true) return
        suggestion = coroutines.launch {
            listRead()
            if (target?.videoId != current) return@launch
            listNext()?.let {
                suggestion = null
                open(it.videoId, keepQueue = true)
                return@launch
            }
            val found = runCatching { related(current) }.getOrNull() ?: return@launch
            if (target?.videoId != current) return@launch
            suggestion = null
            open(found.videoId)
        }
    }

    fun previous() {
        val current = target?.videoId ?: return
        val before = list?.previous(current, playlist)
        if (before != null) open(before.videoId, keepQueue = true) else player.restart()
    }

    fun toggleShuffle() {
        val current = target?.videoId ?: return
        val videos = list?.videos?.map { it.videoId } ?: return
        playlist = playlist?.toggleShuffle(videos, current)
    }

    fun cycleRepeat() { playlist = playlist?.cycleRepeat() }

    private companion object {
        const val DETAILS_AFTER_MS = 5_000L
        val REREAD_AFTER_MS = longArrayOf(2_000, 8_000)
    }
}
