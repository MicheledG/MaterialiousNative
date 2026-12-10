package it.micheledg.materialious.player.playback

import it.micheledg.materialious.sabr.PlayerReloader
import it.micheledg.materialious.sabr.PoTokenSession
import it.micheledg.materialious.sabr.SabrClient
import it.micheledg.materialious.sabr.SabrClock
import it.micheledg.materialious.sabr.SabrConfig
import it.micheledg.materialious.sabr.SabrFormat
import it.micheledg.materialious.sabr.SabrListener
import it.micheledg.materialious.sabr.SabrTransport
import it.micheledg.materialious.sabr.SegmentSink
import it.micheledg.materialious.sabr.TrackType
import java.io.Closeable
import java.io.IOException
import java.io.InterruptedIOException
import java.util.ArrayDeque

/** One media segment as the server delivered it. */
class SabrSegment(val startMs: Long, val durationMs: Long, val data: ByteArray)

/** A reader holds a stream from an epoch that a seek or a quality switch has replaced. */
class EpochSupersededException : IOException("The stream was replaced by a seek or a quality switch")

/**
 * One SABR playback shared by the audio and the video reader of a player.
 *
 * SABR answers one request with interleaved audio and video, so the two tracks cannot each pull
 * their own bytes. A pump thread runs [SabrClient.step] and files every segment under its track;
 * the readers (Media3 loader threads, through [SabrDataSource]) take them in order and block when
 * their queue is empty. The pump asks for more only while less than [readaheadMs] is buffered ahead
 * of the player's playhead, which the player reports with [reportPlayhead].
 *
 * A seek outside what the player holds, or a video format switch, starts a new epoch: queued
 * segments are dropped, the request in flight is cut short and the next request asks from the new
 * position. Readers of an older epoch fail with [EpochSupersededException].
 */
class SabrSession(
    config: SabrConfig,
    transport: SabrTransport,
    tokens: PoTokenSession,
    reloader: PlayerReloader? = null,
    /** Where playback begins: the first request asks from here, and a reader's first open at 0 is read as this position. */
    private val startPositionMs: Long = 0,
    private val readaheadMs: Long = 30_000,
    private val maxQueuedBytes: Long = 64L * 1024 * 1024,
    private val clock: SabrClock = SabrClock.System,
    listener: SabrListener = object : SabrListener {},
    private val log: (String) -> Unit = {},
) : Closeable {
    private class Queue {
        val segments = ArrayDeque<SabrSegment>()
        var init: ByteArray? = null
        var queuedBytes = 0L
        var lastEndMs = 0L
    }

    private val lock = Object()
    private val queues = mapOf(TrackType.AUDIO to Queue(), TrackType.VIDEO to Queue())

    private val client = SabrClient(config, transport, tokens, SegmentSink { track, header, start, dur, data ->
        onSegment(track, header.isInitializationSegment, start, dur, data)
    }, reloader, listener, clock)

    private var closed = false
    private var failure: Throwable? = null

    /** True once the pump gave up (its retries ran out): the session cannot continue. */
    val hasFailed: Boolean get() = synchronized(lock) { failure != null }
    private var streamEnded = false

    // Epoch bookkeeping, all under [lock].
    private var epoch = 0
    private var epochTargetMs = startPositionMs
    private var epochOpened = HashSet<TrackType>()
    private val handed = HashMap<TrackType, Int>()
    private var initialTargetMs = startPositionMs
    private var firstOpened = HashSet<TrackType>()
    private var pendingSeekMs: Long? = if (startPositionMs > 0) startPositionMs else null
    private var pendingVideo: SabrFormat? = null
    private var generation = 0

    @Volatile
    private var playheadMs = 0L

    private val thread = Thread(::pump, "sabr-session").apply { isDaemon = true }

    /** Requests the pump has made, for diagnostics. */
    @Volatile
    var requests = 0
        private set

    fun note(message: String) = log(message)

    fun start() {
        thread.start()
    }

    /** The player's position, so the pump keeps [readaheadMs] ahead of it and no more. */
    fun reportPlayhead(ms: Long) {
        playheadMs = ms
        synchronized(lock) { lock.notifyAll() }
    }

    /** Which video format generation readers must belong to; a switch makes older readers fail. */
    fun currentGeneration(): Int = synchronized(lock) { generation }

    /**
     * A reader starts at [targetMs]. The first reader at the epoch's position joins it. A reader
     * that opens again at that position before any segment was handed to its track (Media3 opens at
     * 0 to learn the header, then again at the resume position) rejoins it too; only a repeated seek
     * after data was consumed starts a new one. A track's first open at 0 means the session's start
     * position, so a resumed video does not spend an epoch at 0.
     * Returns the epoch the reader belongs to.
     */
    fun openStream(track: TrackType, readerGeneration: Int, targetMs: Long): Int = synchronized(lock) {
        if (closed) throw IOException("The session is closed")
        if (readerGeneration != generation) throw EpochSupersededException()
        val effective = if (targetMs == 0L && firstOpened.add(track)) initialTargetMs else targetMs.also { firstOpened += track }
        if (effective == epochTargetMs && (track !in epochOpened || (handed[track] ?: 0) == 0)) {
            epochOpened += track
            return epoch
        }
        startEpoch(effective)
        epochOpened += track
        epoch
    }

    /** Starts a new epoch at [ms]: what was queued belongs to the old one. */
    private fun startEpoch(ms: Long) {
        epoch++
        log("epoch $epoch at $ms ms")
        epochTargetMs = ms
        epochOpened = HashSet()
        handed.clear()
        queues.values.forEach { it.segments.clear(); it.queuedBytes = 0; it.lastEndMs = 0 }
        streamEnded = false
        pendingSeekMs = ms
        client.abortRequested = true
        lock.notifyAll()
    }

    /**
     * Quality switch: from [positionMs] on, the video comes in [format]. Readers must be recreated
     * (their container header differs); they get the new generation from [currentGeneration].
     */
    fun switchVideo(format: SabrFormat, positionMs: Long): Int = synchronized(lock) {
        generation++
        // The audio header stays: the server does not send it again, and the new readers need it.
        queues.getValue(TrackType.VIDEO).init = null
        pendingVideo = format
        initialTargetMs = positionMs
        firstOpened = HashSet()
        startEpoch(positionMs)
        generation
    }

    /** The container header of [track] (its initialization segment); waits until the server has sent it. */
    fun awaitInit(track: TrackType, epoch: Int): ByteArray = synchronized(lock) {
        while (true) {
            check(epoch)
            queues.getValue(track).init?.let { return it }
            waitLocked()
        }
        @Suppress("UNREACHABLE_CODE") error("unreachable")
    }

    /** The next media segment of [track] for this epoch, or null at the end of the stream. */
    fun awaitSegment(track: TrackType, epoch: Int): SabrSegment? = synchronized(lock) {
        val q = queues.getValue(track)
        var waited = false
        while (true) {
            check(epoch)
            q.segments.pollFirst()?.let {
                q.queuedBytes -= it.data.size
                handed.merge(track, 1, Int::plus)
                log("hand $track segment at ${it.startMs} ms (${it.data.size} B), ${q.segments.size} queued")
                lock.notifyAll()
                return it
            }
            if (streamEnded) return null
            if (!waited) { waited = true; log("$track reader waits for a segment") }
            waitLocked()
        }
        @Suppress("UNREACHABLE_CODE") error("unreachable")
    }

    private fun check(epoch: Int) {
        if (closed) throw IOException("The session is closed")
        failure?.let { throw IOException("SABR playback failed: ${it.message}", it) }
        if (epoch != this.epoch) throw EpochSupersededException()
    }

    private fun waitLocked() {
        try {
            lock.wait(200)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw InterruptedIOException("Interrupted while waiting for media")
        }
    }

    // ---- pump thread

    private fun onSegment(track: TrackType, isInit: Boolean, startMs: Long, durationMs: Long, data: ByteArray) {
        synchronized(lock) {
            val q = queues.getValue(track)
            if (isInit) {
                // Kept across seeks (the server sends it once per format), except the old video format's.
                if (track == TrackType.VIDEO && pendingVideo != null) return
                q.init = data
            } else {
                // A seek is waiting to be applied: this answer is for the old position.
                if (pendingSeekMs != null) return
                log("got $track segment at $startMs ms (${data.size} B)")
                q.segments.addLast(SabrSegment(startMs, durationMs, data))
                q.queuedBytes += data.size
                q.lastEndMs = startMs + durationMs
            }
            lock.notifyAll()
        }
    }

    private fun queuedBytes() = queues.values.sumOf { it.queuedBytes }

    private fun wantsData(): Boolean {
        if (streamEnded) return false
        if (queuedBytes() >= maxQueuedBytes) return false
        val buffered = client.bufferedMs
        return buffered - playheadMs < readaheadMs
    }

    private fun pump() {
        try {
            while (true) {
                var seekTo: Long? = null
                var switchTo: SabrFormat? = null
                synchronized(lock) {
                    while (true) {
                        if (closed) return
                        if (pendingSeekMs != null || wantsData()) break
                        lock.wait(250)
                    }
                    seekTo = pendingSeekMs
                    switchTo = pendingVideo
                    pendingSeekMs = null
                    pendingVideo = null
                }
                switchTo?.let { client.switchVideo(it, seekTo ?: playheadMs) } ?: seekTo?.let { client.seekTo(it) }
                // A newer seek may have arrived while this one was being applied.
                if (synchronized(lock) { pendingSeekMs != null || closed }) continue
                try {
                    requests++
                    client.step()
                } catch (e: it.micheledg.materialious.sabr.SabrException) {
                    if (synchronized(lock) { pendingSeekMs != null || closed }) continue
                    throw e
                }
                synchronized(lock) {
                    if (pendingSeekMs == null && client.endOfStream) streamEnded = true
                    lock.notifyAll()
                }
            }
        } catch (_: InterruptedException) {
            // closed
        } catch (t: Throwable) {
            synchronized(lock) {
                if (!closed) {
                    failure = t
                    log("pump failed: ${t.javaClass.simpleName}: ${t.message}")
                }
                lock.notifyAll()
            }
        }
    }

    override fun close() {
        synchronized(lock) {
            closed = true
            client.abortRequested = true
            lock.notifyAll()
        }
        thread.interrupt()
    }
}
