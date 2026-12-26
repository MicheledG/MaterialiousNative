package it.micheledg.materialious.player

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import it.micheledg.materialious.network.ProxyFetcher
import it.micheledg.materialious.network.Storyboard
import it.micheledg.materialious.player.playback.Sleep
import it.micheledg.materialious.player.playback.LateResume
import it.micheledg.materialious.player.playback.DeferGate
import it.micheledg.materialious.player.playback.LoadTuning
import it.micheledg.materialious.player.playback.StartupProbe
import it.micheledg.materialious.player.playback.StartupTrace
import it.micheledg.materialious.player.playback.SleepTimer
import it.micheledg.materialious.player.playback.FrameSource
import it.micheledg.materialious.player.playback.StoryboardFrames
import it.micheledg.materialious.player.captions.CaptionChoice
import it.micheledg.materialious.player.captions.CaptionParser
import it.micheledg.materialious.player.captions.CaptionTimeline
import it.micheledg.materialious.player.captions.CaptionTrackInfo
import it.micheledg.materialious.player.chapters.Chapters
import it.micheledg.materialious.player.playback.AutoQuality
import it.micheledg.materialious.player.playback.LoadRetryPolicy
import it.micheledg.materialious.player.playback.NetworkSwitchGuard
import it.micheledg.materialious.player.playback.Recovery
import it.micheledg.materialious.player.playback.RecoveryPolicy
import it.micheledg.materialious.player.playback.loadWithRetry
import it.micheledg.materialious.player.playback.LoadedVideo
import it.micheledg.materialious.player.playback.ManifestKind
import it.micheledg.materialious.player.playback.Playback
import it.micheledg.materialious.player.playback.PlayerFailure
import it.micheledg.materialious.player.playback.PlaybackMetrics
import it.micheledg.materialious.player.playback.SabrMediaSource
import it.micheledg.materialious.player.playback.SkipAction
import it.micheledg.materialious.player.playback.SponsorBlockApi
import it.micheledg.materialious.player.playback.SponsorBlockPrefs
import it.micheledg.materialious.player.playback.SponsorSegment
import it.micheledg.materialious.player.playback.SponsorSkipper
import it.micheledg.materialious.player.playback.VideoLoader
import it.micheledg.materialious.player.service.PlaybackService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "MatPlayer"

/** The web seeks one second past a segment's end; so does this. */
private const val SKIP_PAD_MS = 1_000L

/** What stays behind the playhead for a seek back without a fetch. */
internal const val LOAD_BACK_BUFFER_MS = 20_000

/** The most the buffer may hold in bytes, back buffer included: about 70 s of 1440p60, and never more than a third of the heap. */
internal fun targetBufferBytes(maxHeapBytes: Long): Int = minOf(128L shl 20, maxHeapBytes / 3).toInt()

private const val LOAD_MIN_BUFFER_MS = 60_000
private const val LOAD_MAX_BUFFER_MS = 120_000
private const val LOAD_BUFFER_FOR_PLAYBACK_MS = LoadTuning.START_MS
private const val LOAD_BUFFER_AFTER_REBUFFER_MS = LoadTuning.AFTER_REBUFFER_MS
private const val DEFER_CAP_MS = 15_000L
/** The wake lock between two videos gives up after this long, whatever happened. */
private const val AWAKE_CAP_MS = 60_000L
private const val INITIAL_BITRATE_ESTIMATE = LoadTuning.INITIAL_BITRATE

/** An automatic SponsorBlock skip the viewer is told about, with Undo. */
data class SkipNotice(val category: String)

/**
 * Owns the one [ExoPlayer] of the app, the playback loaded into it and the state the screen shows.
 * One instance per process (the media session service and the screen share it), so playback goes on
 * when the screen is not on top.
 */
class PlaybackController private constructor(private val app: Application) {
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val player: ExoPlayer = ExoPlayer.Builder(app)
        .setBandwidthMeter(androidx.media3.exoplayer.upstream.DefaultBandwidthMeter.Builder(app).setInitialBitrateEstimate(INITIAL_BITRATE_ESTIMATE).build())
        .setLoadControl(if (debugFlag(app, "debug-baseline")) androidx.media3.exoplayer.DefaultLoadControl() else loadControl())
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
            /* handleAudioFocus = */ true,
        )
        .setHandleAudioBecomingNoisy(true)
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .setSeekBackIncrementMs(10_000)
        .setSeekForwardIncrementMs(10_000)
        .build()

    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    private val _captions = MutableStateFlow<CaptionTimeline?>(null)
    /** The caption text to draw, null while none is loaded. */
    val captions: StateFlow<CaptionTimeline?> = _captions.asStateFlow()

    private val _notices = MutableSharedFlow<SkipNotice>(extraBufferCapacity = 4)
    /** A SponsorBlock segment was skipped; the screen shows the notice with Undo. */
    val notices: SharedFlow<SkipNotice> = _notices.asSharedFlow()

    private val _captionsFailed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** The captions asked for could not be read; the screen says so. */
    val captionsFailed: SharedFlow<Unit> = _captionsFailed.asSharedFlow()

    private val _skipOffer = MutableStateFlow<SponsorSegment?>(null)
    /** The segment in manual mode the playhead is inside, for the Skip button; null outside one. */
    val skipOffer: StateFlow<SponsorSegment?> = _skipOffer.asStateFlow()

    private val _frames = MutableStateFlow<FrameSource?>(null)
    /** The pictures of the seek preview for the video loaded; null while unknown or when the video has no storyboard. */
    val frames: StateFlow<FrameSource?> = _frames.asStateFlow()
    private var framesJob: Job? = null
    private var framesFor: String? = null

    private val _autoplay = MutableStateFlow(false)
    /** Whether a video that ends is followed by the next one; starts from the profile's setting, the player's switch flips it. */
    val autoplay: StateFlow<Boolean> = _autoplay.asStateFlow()

    /** A flip on the player, which is also written to the profile: the setting is known as this from here on. */
    fun setAutoplay(on: Boolean) { _autoplay.value = on; settingSeen = on }

    /**
     * Whether the page is there to show the countdown: the screen says so (app in front, player open, not in picture in
     * picture). Read when the video ends; otherwise what comes next starts at once.
     */
    var countdownShown: () -> Boolean = { true }

    private val _upNext = MutableStateFlow(false)
    /** The video ended with autoplay on: the screen counts down, then calls [autoplayNow], or the viewer calls [cancelAutoplay]. */
    val upNext: StateFlow<Boolean> = _upNext.asStateFlow()

    /** Pauses at the set time or at the end of the video; see [setSleep]. */
    private val sleepTimer = SleepTimer(scope) { pause() }
    val sleep: StateFlow<Sleep> = sleepTimer.state

    fun setSleep(choice: Sleep) = sleepTimer.set(choice)

    private val metrics = PlaybackMetrics()
    private var plainHeights: List<Int> = emptyList()
    /** Videos whose plain streams were refused: they play over SABR for the rest of this process. */
    private val plainBlocked = HashSet<String>()
    private var plainStartRetries = 0
    private var metadataJob: Job? = null
    private var captionsJob: Job? = null

    private var skipper: SponsorSkipper? = null
    private var skipJob: Job? = null
    internal var endedHandled = false
    private val sponsorHttp by lazy { okhttp3.OkHttpClient() }

    internal var env: PlayerEnvironment? = null
    private var loaded: LoadedVideo? = null
    /**
     * The player still holds the video being replaced, paused, until the new source takes its place: an empty player
     * would take the media service out of the foreground, and Android does not let it back in from the background.
     */
    private var replacing = false
    /** Awake from the end of a video, or the start of a load, until the player has the next one and holds its own lock. */
    private val awake by lazy {
        app.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "materialious:next").apply { setReferenceCounted(false) }
    }
    private var loading: Job? = null
    private var poll: Job? = null
    private var autoQuality: AutoQuality? = null
    /** Stage timings of the open video, logged under the `Startup` tag. */
    val startup = StartupTrace(sink = { android.util.Log.i("Startup", it) })
    private val lateResume = LateResume()
    private var viewerSeeked = false
    /** Every seek the app did not make by itself, over all videos: a later look at the history stands down after one. */
    var viewerSeeks = 0
        private set
    private var ownSeek = false
    private val deferred = ArrayList<() -> Unit>()
    private var firstFrameSeen = false
    private val deferGate = DeferGate()

    /**
     * Runs [block] once [DeferGate] opens (a buffer ahead of the playhead after the first frame), or
     * [DEFER_CAP_MS] after the start, so nothing that is not needed to keep playing (storyboards,
     * SponsorBlock, the web player response) competes with the first segments.
     */
    private fun afterFirstFrame(block: () -> Unit) {
        if (firstFrameSeen) block() else deferred += block
    }

    private fun runDeferred() {
        firstFrameSeen = true
        main.removeCallbacks(deferCap)
        val jobs = deferred.toList()
        deferred.clear()
        jobs.forEach { it() }
    }

    private val deferCap = Runnable { runDeferred() }

    /**
     * The saved position of [videoId] arrived after the video was opened. Before the source is attached it
     * becomes the load's start position; after, a seek while the viewer has played under 4 s and has not
     * sought. True when the position will be, or was, applied.
     */
    fun resumeAt(videoId: String, positionMs: Long): Boolean {
        if (positionMs <= 0 || isLive(videoId)) return false
        val attached = loaded?.videoId == videoId && player.mediaItemCount > 0
        if (!attached) {
            lateResume.hint(videoId, positionMs)
            return true
        }
        if (!LateResume.accepts(player.currentPosition, viewerSeeked)) return false
        ownSeekTo(positionMs)
        return true
    }

    /** Whether [videoId] is loaded and is a live: no position in it is kept or restored. */
    fun isLive(videoId: String): Boolean = loaded?.let { it.videoId == videoId && it.isLive } == true

    /** A seek the viewer did not ask for. */
    private fun ownSeekTo(positionMs: Long) {
        ownSeek = true
        player.seekTo(positionMs)
    }

    private var lastProgressMs = 0L
    private var resumeAfterLoadMs = 0L
    private val loadRetry = LoadRetryPolicy()
    private val recovery = RecoveryPolicy()
    private var resumeJob: Job? = null
    /** Where [resumeJob] takes the player back to: a seek made while it waits moves it. */
    private var recoverAtMs = 0L
    private var networkWatch: ConnectivityManager.NetworkCallback? = null

    init {
        player.addAnalyticsListener(StartupProbe(player, startup))
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) { if (!replacing) this@PlaybackController.onPlayerError(error) }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) recovery.onPlaying() else reportProgress(force = true)
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                // An explicit Play takes back a pause asked for during the load.
                if (playWhenReady) pausedWhileLoading = false
                // Play pressed while the next video loads must not bring the old one back; the new one starts by itself.
                if (playWhenReady && replacing) { player.pause(); return }
                // Playing again after the session was let go (picture in picture dismissed): the notification comes back with it.
                if (playWhenReady && loaded != null) {
                    ensureService()
                    // Said as it starts again: the history is asked before the old place is written.
                    reportProgress(force = true)
                }
            }
            override fun onRenderedFirstFrame() {
                if (replacing) return
                metrics.firstFrame()
                startup.mark("first-frame")
                deferGate.onFirstFrame()
                log(metrics.summary())
            }
            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                if (replacing) return
                // A video that repeats never ends: its next round is the end the sleep timer waits for.
                if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
                    sleepTimer.videoEnded()
                    // And its next round is where it was watched to the end.
                    loaded?.let { env?.onProgress?.invoke(it.videoId, oldPosition.positionMs, it.durationMs) }
                }
                if (reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT) metrics.seekStarted()
                if (reason == Player.DISCONTINUITY_REASON_SEEK) recoverAtMs = newPosition.positionMs
                if (reason == Player.DISCONTINUITY_REASON_SEEK) { if (ownSeek) ownSeek = false else { viewerSeeked = true; viewerSeeks++ } }
            }
            override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
                if (!holdingSpeed) chosenSpeed = playbackParameters.speed
            }
            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                if (loaded?.playback is Playback.Plain && videoSize.height > 0) _state.update { it.copy(playingHeight = videoSize.height) }
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (replacing) return
                val wasStalls = metrics.stalls
                metrics.onBuffering(playbackState == Player.STATE_BUFFERING, player.playWhenReady)
                if (metrics.stalls != wasStalls) log("stall ${metrics.stalls} at ${player.currentPosition} ms, buffered ahead ${(player.bufferedPosition - player.currentPosition).coerceAtLeast(0)} ms")
                if (playbackState == Player.STATE_READY && metrics.stalls > 0) log(metrics.summary())
                if (playbackState == Player.STATE_ENDED) onEnded() else {
                    endedHandled = false
                    _upNext.value = false
                }
            }
        })
        watchNetwork()
    }

    /**
     * Wifi to mobile and back: the old connection's sockets are dead, so the backend client drops
     * them and the proxied requests under way are retried on the new network at once. Playback goes
     * on from its buffer meanwhile.
     */
    private fun watchNetwork() {
        val manager = app.getSystemService(ConnectivityManager::class.java) ?: return
        val guard = NetworkSwitchGuard {
            log("default network changed")
            env?.backend?.onNetworkChanged()
        }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = guard.onAvailable(network)
            override fun onLost(network: Network) = guard.onLost(network)
        }
        runCatching { manager.registerDefaultNetworkCallback(callback, main) }
            .onSuccess { networkWatch = callback }
            .onFailure { log("could not watch the network: ${it.message}") }
    }

    private fun loadControl() = androidx.media3.exoplayer.DefaultLoadControl.Builder()
        // Buffer a minute ahead and up to two: a stutter is a buffer that ran dry. The bytes win over the seconds, so a high
        // bitrate cannot fill the heap.
        .setBufferDurationsMs(LOAD_MIN_BUFFER_MS, LOAD_MAX_BUFFER_MS, LOAD_BUFFER_FOR_PLAYBACK_MS, LOAD_BUFFER_AFTER_REBUFFER_MS)
        .setTargetBufferBytes(targetBufferBytes(Runtime.getRuntime().maxMemory()))
        .setPrioritizeTimeOverSizeThresholds(false)
        .setBackBuffer(LOAD_BACK_BUFFER_MS, true)
        .build()

    private fun log(message: String) {
        android.util.Log.i(TAG, message)
        env?.log?.invoke(message)
    }

    /**
     * Starts [videoId]. Does nothing when it is the video already loaded (the screen came back);
     * pass [force] to reload it.
     */
    fun play(environment: PlayerEnvironment, videoId: String, startPositionMs: Long = 0, force: Boolean = false) {
        short = false
        env = environment
        followSetting(environment)
        val current = _state.value
        if (!force && current.videoId == videoId && current.phase != Phase.FAILED && current.phase != Phase.IDLE) return
        plainStartRetries = 0
        start(videoId, startPositionMs)
    }

    /** What is loaded was asked for by Shorts. */
    private var short = false

    /** [play] for a Short. */
    fun playShort(environment: PlayerEnvironment, videoId: String) {
        // A swipe leaves the one before where it is: said now, while it is still known.
        if (_state.value.videoId != videoId) reportProgress(force = true)
        play(environment, videoId)
        short = true
    }

    private var shortsPage = 0

    /** A page of Shorts is on screen: its videos repeat. The number is the page's, for [leaveShorts] and [holdShort]. */
    fun enterShorts(): Int {
        player.repeatMode = Player.REPEAT_MODE_ONE
        return ++shortsPage
    }

    /**
     * Shorts is gone from the screen, maybe a moment after a video took the player over: that one plays on. So does the
     * Short of another page opened meanwhile, the tab fading away while the viewer is up.
     */
    fun leaveShorts(page: Int = shortsPage) {
        if (page != shortsPage) return
        player.volume = 1f
        if (!short && _state.value.videoId != null) { holdPlayback(false); return }
        player.repeatMode = Player.REPEAT_MODE_OFF
        // The page stops before it goes, which holds the player: the hold ends here, or no video after it would start.
        background.reset()
        background.release()
        stop()
    }

    /** The Shorts page went to the background ([on]) or came back; a video that took the player over is not its to hold. */
    fun holdShort(on: Boolean, page: Int = shortsPage) {
        if (page != shortsPage) return
        if (!on) { holdPlayback(false); return }
        if (!short && _state.value.videoId != null) return
        holdPlayback(true)
        player.pause()
    }

    /** Another profile watches from here on: what the last one set for its own videos goes. */
    fun profileLeft() {
        sleepTimer.set(Sleep.Off)
        settingSeen = null
    }

    private var settingSeen: Boolean? = null

    /** The switch follows the profile's setting whenever that changes; a flip on the player is written back, so both agree. */
    private fun followSetting(environment: PlayerEnvironment) {
        if (settingSeen == environment.prefs.autoplayNext) return
        settingSeen = environment.prefs.autoplayNext
        _autoplay.value = environment.prefs.autoplayNext
    }

    /** Loads the video again from where it stopped. */
    fun retry() {
        val id = _state.value.videoId ?: return
        val position = player.currentPosition.takeIf { it > 0 } ?: resumeAfterLoadMs
        start(id, position)
    }

    internal fun onEnded() {
        val environment = env ?: return
        if (endedHandled) return
        // "End of video" on the sleep timer wins over autoplay: the viewer fell asleep, the next video must not start.
        if (sleepTimer.videoEnded()) { endedHandled = true; return }
        // A playlist goes on whatever the autoplay switch says, as in the YouTube app.
        if (!_autoplay.value && !environment.playsOn()) return
        endedHandled = true
        val open = environment.onEnded ?: return
        if (countdownShown()) _upNext.value = true else {
            stayAwake()
            open()
        }
    }

    /** The countdown ran out: opens what comes next. */
    fun autoplayNow() {
        if (!_upNext.value) return
        _upNext.value = false
        stayAwake()
        env?.onEnded?.invoke()
    }

    /** The viewer cancelled the countdown. */
    fun cancelAutoplay() {
        _upNext.value = false
    }

    private val background = BackgroundHold()

    /** True while a load that finishes would wait instead of playing. */
    internal val holding: Boolean get() = background.held

    /** See [BackgroundHold]: while held, a load that finishes waits; ending the hold starts what was waiting. */
    fun holdPlayback(hold: Boolean) {
        if (hold) background.hold(loading = _state.value.phase == Phase.LOADING && !pausedWhileLoading)
        else if (background.release()) player.playWhenReady = true
    }

    /** A load under way ends paused: the player is already paused then, so pausing it alone would be forgotten. */
    var pausedWhileLoading by mutableStateOf(false)
        private set

    /** The viewer (or the sleep timer, or a TV taking the video over) pauses: it holds for a load under way too. */
    fun pause() {
        notePause()
        player.pause()
    }

    private fun notePause() {
        if (_state.value.phase == Phase.LOADING) pausedWhileLoading = true
        // Nothing that was waiting to start does so after a pause.
        background.reset()
        resumeOnUncover = false
    }

    private fun startPlaying() {
        if (pausedWhileLoading) return
        if (covered) { resumeOnUncover = true; return }
        if (background.requestPlay()) player.playWhenReady = true
    }

    private var covered = false
    private var resumeOnUncover = false

    /**
     * Another screen lies over the app (a PIN prompt, Add profile): the video waits underneath. Uncovering goes on with
     * it when it was playing and [resume] holds (the same profile is still in use).
     */
    fun cover(on: Boolean, resume: Boolean = true) {
        if (on) {
            covered = true
            resumeOnUncover = player.playWhenReady && loaded != null
            player.pause()
        } else {
            covered = false
            if (resumeOnUncover && resume) player.play()
            resumeOnUncover = false
        }
    }

    /**
     * Moves [videoId], already open, to [positionMs]; a load still running starts there instead. [own] is a move the
     * viewer did not ask for.
     */
    fun jumpTo(videoId: String, positionMs: Long, own: Boolean = false) {
        if (_state.value.videoId != videoId) return
        if (loaded?.videoId != videoId || player.mediaItemCount == 0) start(videoId, positionMs)
        else if (!own) player.seekTo(positionMs)
        else if (!isLive(videoId)) ownSeekTo(positionMs)
    }

    /** Reports the position now, before the video is replaced. */
    fun flushProgress() = reportProgress(force = true)

    /** What the viewer chose for a video, kept while it is loaded again (recovery, Try again). */
    private class Choices(val videoId: String, val height: Int?, val captionsOn: Boolean, val caption: CaptionTrackInfo?)

    private var choices: Choices? = null

    /** The speed set for the open video, during its loads too; null until one is set. A held 2x is not a choice. */
    private var chosenSpeed: Float? = null
    private var holdingSpeed = false

    /** The screen says when a finger holds the video at 2x: from before the speed goes up until after it is back. */
    fun holdSpeed(on: Boolean) { holdingSpeed = on }

    /** The speed a load of the open video starts at. A live has nothing ahead to play faster into: the default is not for it. */
    internal fun loadSpeed(default: Float, isLive: Boolean = false): Float = chosenSpeed ?: if (isLive) 1f else default

    private fun stayAwake() = awake.acquire(AWAKE_CAP_MS)

    private fun letSleep() { if (awake.isHeld) awake.release() }

    private fun start(videoId: String, startPositionMs: Long) {
        val environment = env ?: return
        background.reset()
        pausedWhileLoading = false
        val now = _state.value
        choices = if (loaded?.videoId == videoId) Choices(videoId, now.selectedHeight, now.captionsOn, now.activeCaption)
        else choices?.takeIf { it.videoId == videoId }
        if (now.videoId != videoId) chosenSpeed = null
        stayAwake()
        release(keepItem = true)
        metrics.requested()
        startup.begin(videoId)
        viewerSeeked = false
        firstFrameSeen = false
        deferGate.begin()
        deferred.clear()
        main.removeCallbacks(deferCap)
        main.postDelayed(deferCap, DEFER_CAP_MS)
        lateResume.keepOnlyFor(videoId)
        endedHandled = false
        chapterTitle = null
        _upNext.value = false
        resumeAfterLoadMs = startPositionMs
        _state.value = PlayerUiState(videoId = videoId, phase = Phase.LOADING)
        _captions.value = null
        if (framesFor != videoId) { framesJob?.cancel(); _frames.value = null }
        afterFirstFrame { loadFrames(videoId, environment) }
        ensureService()
        environment.debugClip?.invoke(videoId)?.let { item ->
            replacing = false
            player.setMediaItem(item, startPositionMs)
            player.prepare()
            startPlaying()
            letSleep()
            _state.update { it.copy(phase = Phase.READY, title = item.mediaMetadata.title?.toString(), author = item.mediaMetadata.artist?.toString()) }
            return
        }
        loading = scope.launch {
            val result = runCatching {
                try {
                    // A bot check or a dropped connection is asked again, with a fresh session and a
                    // fresh playback token, before the viewer sees it; the position is kept throughout.
                    loadWithRetry(
                        loadRetry,
                        onRetry = { next, failure, wait ->
                            log("load try ${next - 1} failed (${failure.kind}: ${failure.message}); try $next in $wait ms")
                            _state.update { it.copy(phase = Phase.LOADING, attempt = next, failure = null) }
                        },
                    ) { attempt ->
                        withContext(Dispatchers.IO) {
                            VideoLoader(environment.backend, log = ::log, onPlainAnswer = { startup.mark("plain-answer") })
                                .load(
                                    videoId, startPositionMs, environment.replay?.invoke(videoId), environment.formatPreferences, freshToken = attempt > 1,
                                    allowPlain = environment.plainFirst && !debugFlag(app, "debug-baseline") && !debugFlag(app, "debug-no-plain") && videoId !in plainBlocked, plainMaxHeight = environment.autoMaxHeight,
                                )
                                .also { v ->
                                    v.replay?.let { environment.saveReplay?.invoke(videoId, it) }
                                    environment.recordFixture?.invoke("player-$videoId.scrubbed.json", v.scrubbedResponse)
                                }
                        }
                    }
                } catch (t: Throwable) {
                    // Another video was opened or the player closed: nothing of this load applies any more.
                    if (t is kotlinx.coroutines.CancellationException) throw t
                    // The tries ran out: final for the video unless a fallback stream exists.
                    val failure = PlayerFailure.from(t)
                    val fallback = withContext(Dispatchers.IO) { environment.fallback?.resolve(videoId) }
                    if (fallback != null && failure.kind != PlayerFailure.Kind.SIGN_IN) {
                        log("falling back to ${fallback.kind} after ${failure.kind}: ${failure.message}")
                        fallbackVideo(videoId, fallback)
                    } else {
                        throw failure
                    }
                }
            }
            // A cancelled load ends here: a newer one owns the state now.
            ensureActive()
            result.onSuccess { video -> attach(video, startPositionMs, environment) }
                .onFailure { t ->
                    val failure = PlayerFailure.from(t)
                    log("load failed: ${failure.kind} ${failure.message}")
                    // Nothing takes the old video's place: it goes, so that Play does not bring it back.
                    clearPlayer()
                    letSleep()
                    _state.update { it.copy(phase = Phase.FAILED, failure = failure) }
                }
        }
    }

    /** Fetches the storyboard levels beside the load (through the app's Invidious link) and keeps the best one for the preview. */
    private fun loadFrames(videoId: String, environment: PlayerEnvironment) {
        // A reload of the same video (recovery, retry) keeps what it has.
        if (framesFor == videoId) return
        framesJob?.cancel()
        _frames.value = null
        framesFor = videoId
        val source = environment.storyboards ?: return
        framesJob = scope.launch {
            val level = withContext(Dispatchers.IO) {
                runCatching { Storyboard.best(source(videoId)) }.onFailure { log("storyboards failed: ${it.javaClass.simpleName}: ${it.message}") }.getOrNull()
            } ?: return@launch
            val fetcher = ProxyFetcher(environment.backend)
            _frames.value = StoryboardFrames(level, { url ->
                withContext(Dispatchers.IO) {
                    runCatching { fetcher.open(url).use { r -> if (r.isSuccessful) r.body.bytes() else null } }
                        .onFailure { log("storyboard sheet failed: ${it.javaClass.simpleName}: ${it.message}") }
                        .getOrNull()
                }
            })
        }
    }

    private fun fallbackVideo(videoId: String, stream: FallbackStream): LoadedVideo = LoadedVideo(
        videoId, null, 0, false, null, emptyList(), null,
        Playback.Manifest(stream.url, stream.kind), it.micheledg.materialious.player.playback.ThroughputEstimator(), "",
    ).also { viaProxy[videoId] = stream.viaProxy }

    private val viaProxy = HashMap<String, Boolean>()

    private fun attach(video: LoadedVideo, requestedStartMs: Long, environment: PlayerEnvironment) {
        startup.mark("load-ready")
        // A saved position that came while the load ran is the start position itself, not a seek after it.
        val startPositionMs = startPosition(video.isLive, requestedStartMs, if (requestedStartMs == 0L) lateResume.take(video.videoId) else null)
        loaded = video
        val chapters = environment.chapters?.let { Chapters(it) } ?: Chapters.fromDescription(video.description, video.durationMs)
        val kept = choices?.takeIf { it.videoId == video.videoId }
        choices = null
        val choice = environment.captionRules.choose(video.spokenLanguage, video.captionTracks)
        // Read before the new source: setting it is what ends the old video.
        val speed = loadSpeed(environment.prefs.speed, video.isLive)
        replacing = false
        when (val playback = video.playback) {
            is Playback.Sabr -> {
                playback.session.start()
                autoQuality = AutoQuality(playback.ladder, environment.autoMaxHeight)
                player.setMediaSource(
                    SabrMediaSource.create(playback.session, video.videoId, video.durationMs, playback.video, playback.audio, title = video.title, metadata = mediaMetadata(video, environment)),
                    startPositionMs,
                )
            }
            is Playback.Plain -> {
                autoQuality = null
                plainHeights = playback.streams.heights
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setMaxVideoSize(Int.MAX_VALUE, environment.autoMaxHeight).setMinVideoSize(0, 0).build()
                player.setMediaSource(plainSource(environment, video, playback), startPositionMs)
            }
            is Playback.Manifest -> {
                autoQuality = null
                // The quality picked on the video before stays with the player, and a manifest offers no choice to undo it with.
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearVideoSizeConstraints().setMinVideoSize(0, 0).build()
                player.setMediaSource(manifestSource(environment, video, playback), startPositionMs)
            }
        }
        player.playbackParameters = PlaybackParameters(speed)
        player.prepare()
        startPlaying()
        letSleep()
        startup.mark("player-prepare")
        afterFirstFrame { if (loaded === video) startSponsorBlock(video, environment) }
        val sabr = video.playback as? Playback.Sabr
        _state.update {
            it.copy(
                phase = Phase.READY,
                failure = null,
                title = video.title,
                author = video.author,
                durationMs = video.durationMs,
                isLive = video.isLive,
                manifestPlayback = video.playback is Playback.Manifest,
                heights = sabr?.ladder?.map { f -> f.height } ?: (video.playback as? Playback.Plain)?.streams?.heights.orEmpty(),
                playingHeight = sabr?.video?.height,
                selectedHeight = null,
                chapters = chapters,
                captionTracks = video.captionTracks,
            )
        }
        kept?.height?.takeIf { it in _state.value.heights }?.let(::selectQuality)
        if (kept == null) {
            if (choice is CaptionChoice.Track) enableCaptions(choice.track)
        } else if (kept.captionsOn) {
            video.captionTracks.firstOrNull { it.languageCode == kept.caption?.languageCode && it.isAuto == kept.caption.isAuto }?.let(::enableCaptions)
        }
        startPolling(video)
        if (video.playback is Playback.Plain) afterFirstFrame { describeInBackground(video, environment) }
    }

    /**
     * Plain streams start without the title, channel and description (the backend's answer has only
     * streams), so they are read from the web player response beside playback.
     */
    private fun describeInBackground(video: LoadedVideo, environment: PlayerEnvironment) {
        metadataJob?.cancel()
        metadataJob = scope.launch {
            val meta = withContext(Dispatchers.IO) {
                runCatching { VideoLoader(environment.backend, log = ::log).loadMetadata(video.videoId) }
                    .onFailure { log("metadata failed: ${it.javaClass.simpleName}: ${it.message}") }
                    .getOrNull()
            } ?: return@launch
            if (_state.value.videoId != video.videoId) return@launch
            startup.mark("details-ready")
            val chapters = environment.chapters?.let { Chapters(it) } ?: Chapters.fromDescription(meta.description, video.durationMs)
            _state.update { it.copy(title = meta.title ?: it.title, author = meta.author ?: it.author, chapters = chapters) }
            // The notification and lock screen name the video; the same item with its metadata filled in.
            val current = player.currentMediaItem ?: return@launch
            player.replaceMediaItem(0, current.buildUpon().setMediaMetadata(
                MediaMetadata.Builder().setTitle(meta.title).setArtist(meta.author)
                    .setArtworkUri(environment.artwork?.invoke(video.videoId)?.toUri()).build(),
            ).build())
        }
    }

    private fun plainSource(environment: PlayerEnvironment, video: LoadedVideo, playback: Playback.Plain): MediaSource {
        val backend = environment.backend
        // The addresses are on the backend: its own connection pool keeps the connections alive between segments.
        val http = androidx.media3.datasource.okhttp.OkHttpDataSource.Factory(backend.http).also { f ->
            backend.sessionToken?.let { f.setDefaultRequestProperties(mapOf("Authorization" to "Bearer $it")) }
        }
        val base = "https://plain.invalid/${video.videoId}.mpd"
        val manifest = androidx.media3.exoplayer.dash.manifest.DashManifestParser()
            .parse(Uri.parse(base), java.io.ByteArrayInputStream(playback.streams.mpd.toByteArray()))
        val item = MediaItem.Builder()
            .setUri(base)
            .setMimeType(androidx.media3.common.MimeTypes.APPLICATION_MPD)
            .setMediaMetadata(mediaMetadata(video, environment))
            .build()
        return DashMediaSource.Factory(http).createMediaSource(manifest, item)
    }

    /** Fetches the segments of the video and skips (or offers) them as the playhead reaches them. */
    private fun startSponsorBlock(video: LoadedVideo, environment: PlayerEnvironment) {
        skipJob?.cancel()
        skipper = null
        _skipOffer.value = null
        sponsorApplied = environment.prefs.sponsorBlock
        if (_state.value.segments.isNotEmpty()) _state.update { it.copy(segments = emptyList()) }
        val prefs = sponsorApplied ?: return
        if (video.isLive) return
        skipJob = scope.launch {
            val segments = withContext(Dispatchers.IO) { SponsorBlockApi.fetch(sponsorHttp, prefs, video.videoId) }
            if (segments.isEmpty()) return@launch
            log("sponsorblock: ${segments.size} segments")
            if (_state.value.videoId == video.videoId) _state.update { it.copy(segments = segments) }
            val skipper = SponsorSkipper(segments, prefs.categories).also { this@PlaybackController.skipper = it }
            while (isActive) {
                _skipOffer.value = skipper.manualAt(player.currentPosition)
                if (player.isPlaying) when (val action = skipper.check(player.currentPosition)) {
                    is SkipAction.Skip -> {
                        ownSeekTo(action.segment.endMs + SKIP_PAD_MS)
                        log("sponsorblock: skipped ${action.segment.category}")
                        if (prefs.notify) _notices.tryEmit(SkipNotice(action.segment.category))
                    }
                    is SkipAction.Offer -> Unit
                    null -> Unit
                }
                delay(250)
            }
        }
    }

    private var sponsorApplied: SponsorBlockPrefs? = null

    /** The profile's SponsorBlock choices changed (here or on another device) while a video is up: use them from now on. */
    fun updateSponsorBlock(environment: PlayerEnvironment) {
        env = environment
        val video = loaded ?: return
        if (environment.prefs.sponsorBlock == sponsorApplied) return
        startSponsorBlock(video, environment)
    }

    /** Takes the last automatic skip back. */
    fun undoSkip() {
        skipper?.undo()?.let { player.seekTo(it) }
    }

    /** Skips the segment on offer. */
    fun skipTo(positionMs: Long) = player.seekTo(positionMs)

    /** What the notification and the lock screen show: the title, the channel and a picture. */
    private fun mediaMetadata(video: LoadedVideo, environment: PlayerEnvironment): MediaMetadata =
        MediaMetadata.Builder()
            .setTitle(video.title)
            .setArtist(video.author)
            .setArtworkUri(environment.artwork?.invoke(video.videoId)?.toUri())
            .build()

    private fun manifestSource(environment: PlayerEnvironment, video: LoadedVideo, playback: Playback.Manifest): MediaSource {
        val backend = environment.backend
        val proxied = viaProxy[video.videoId] ?: true
        val http = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true).also { f ->
            if (proxied) backend.sessionToken?.let { f.setDefaultRequestProperties(mapOf("Authorization" to "Bearer $it")) }
        }
        val factory = if (proxied) {
            ResolvingDataSource.Factory(http, object : ResolvingDataSource.Resolver {
                override fun resolveDataSpec(dataSpec: DataSpec) = dataSpec.withUri(backend.proxyUrl(dataSpec.uri.toString()).toUri())
                // A live reads its playlist again at the address it reports: the proxy's own would go through the proxy twice.
                override fun resolveReportedUri(uri: android.net.Uri) = backend.proxyTarget(uri.toString()).toUri()
            })
        } else {
            http
        }
        val item = MediaItem.Builder()
            .setUri(playback.url)
            .setMediaMetadata(mediaMetadata(video, environment))
            .build()
        return when (playback.kind) {
            ManifestKind.HLS -> HlsMediaSource.Factory(factory).createMediaSource(item)
            ManifestKind.DASH -> DashMediaSource.Factory(factory).createMediaSource(item)
        }
    }

    private fun startPolling(video: LoadedVideo) {
        poll?.cancel()
        poll = scope.launch {
            val sabr = video.playback as? Playback.Sabr
            while (isActive) {
                val position = player.currentPosition
                sabr?.session?.reportPlayhead(position)
                if (!firstFrameSeen) {
                    val ahead = (player.bufferedPosition - position).coerceAtLeast(0)
                    if (deferGate.isOpen(ahead)) {
                        startup.note("deferred work starts, $ahead ms ahead")
                        runDeferred()
                    }
                }
                if (sabr != null && _state.value.selectedHeight == null) autoSwitch(sabr, video)
                reportProgress(force = false)
                followChapter(position)
                delay(500)
            }
        }
    }

    private fun autoSwitch(sabr: Playback.Sabr, video: LoadedVideo) {
        val auto = autoQuality ?: return
        if (player.playbackState != androidx.media3.common.Player.STATE_READY) {
            auto.hold(System.currentTimeMillis())
            return
        }
        val playing = _state.value.playingHeight ?: return
        val ahead = (player.bufferedPosition - player.currentPosition).coerceAtLeast(0)
        val target = auto.decide(playing, video.throughput.bitsPerSecond, ahead, System.currentTimeMillis()) ?: return
        log("auto quality ${playing}p -> ${target}p (${video.throughput.bitsPerSecond / 1000} kbit/s, ${ahead} ms buffered)")
        switchTo(sabr, video, sabr.ladder.first { it.height == target })
    }

    private fun switchTo(sabr: Playback.Sabr, video: LoadedVideo, format: it.micheledg.materialious.sabr.SabrFormat) {
        val position = player.currentPosition
        val generation = sabr.session.switchVideo(format, position)
        player.setMediaSource(
            SabrMediaSource.create(sabr.session, video.videoId, video.durationMs, format, sabr.audio, generation, video.title, env?.let { mediaMetadata(video, it) } ?: MediaMetadata.Builder().setTitle(video.title).build()),
            position,
        )
        player.prepare()
        _state.update { it.copy(playingHeight = format.height) }
    }

    /** The viewer's choice: a height, or null for Auto. */
    fun selectQuality(height: Int?) {
        val video = loaded ?: return
        if (video.playback is Playback.Plain) {
            _state.update { it.copy(selectedHeight = height) }
            val max = env?.autoMaxHeight ?: 1080
            log("quality ${_state.value.playingHeight}p -> ${height ?: "auto"}")
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().apply {
                if (height == null) { setMaxVideoSize(Int.MAX_VALUE, max); setMinVideoSize(0, 0) } else { setMaxVideoSize(Int.MAX_VALUE, height); setMinVideoSize(0, height) }
            }.build()
            return
        }
        val sabr = video.playback as? Playback.Sabr ?: return
        _state.update { it.copy(selectedHeight = height) }
        if (height != null && height != _state.value.playingHeight) {
            val format = sabr.ladder.firstOrNull { it.height == height } ?: return
            log("quality ${_state.value.playingHeight}p -> ${height}p")
            switchTo(sabr, video, format)
        }
    }

    /** Switches captions on with the rule's track (or English), or off. */
    fun setCaptionsOn(on: Boolean) {
        if (!on) {
            _captions.value = null
            _state.update { it.copy(captionsOn = false, activeCaption = null) }
            return
        }
        val video = loaded ?: return
        val rules = env?.captionRules ?: return
        val choice = rules.pick(video.spokenLanguage, video.captionTracks)
        if (choice is CaptionChoice.Track) enableCaptions(choice.track)
    }

    fun selectCaptionTrack(track: CaptionTrackInfo) = enableCaptions(track)

    private fun enableCaptions(track: CaptionTrackInfo) {
        val environment = env ?: return
        val video = loaded ?: return
        _state.update { it.copy(captionsOn = true, activeCaption = track) }
        captionsJob?.cancel()
        captionsJob = scope.launch {
            val timeline = withContext(Dispatchers.IO) {
                runCatching { fetchCaptions(environment, video.videoId, track) }
                    .onFailure { log("captions failed: ${it.javaClass.simpleName}: ${it.message}") }
                    .getOrNull()
            }
            // The viewer may have switched them off or picked another track meanwhile.
            if (_state.value.activeCaption == track && _state.value.captionsOn) captionsFetched(timeline)
        }
    }

    /** The chosen track arrived, or could not be read: then captions are off again and the screen says so. */
    internal fun captionsFetched(timeline: CaptionTimeline?) {
        _captions.value = timeline
        if (timeline != null) return
        _state.update { it.copy(captionsOn = false, activeCaption = null) }
        _captionsFailed.tryEmit(Unit)
    }

    private fun fetchCaptions(environment: PlayerEnvironment, videoId: String, track: CaptionTrackInfo): CaptionTimeline {
        val fetcher = ProxyFetcher(environment.backend)
        fun get(url: String): String = fetcher.open(url).use { it.body.string() }
        var text = get(track.json3Url())
        if (text.isBlank()) {
            // Timed text for the web client asks for a playback token.
            val pot = environment.backend.poToken(videoId)
            text = get(track.json3Url() + "&pot=" + java.net.URLEncoder.encode(pot, "UTF-8") + "&c=WEB")
        }
        environment.recordFixture?.invoke("captions-$videoId-${track.languageCode}${if (track.isAuto) "-asr" else ""}.json3", text)
        log("captions ${track.languageCode}${if (track.isAuto) " (auto)" else ""}: ${text.length} chars")
        return CaptionTimeline(CaptionParser.parse(text), rollCues = track.isAuto)
    }

    private fun onPlayerError(error: PlaybackException) {
        val video = loaded
        log("player error ${error.errorCodeName}: ${error.cause?.message ?: error.message}")
        if (RecoveryPolicy.isBehindLiveWindow(error.errorCode)) {
            ownSeek = true
            player.seekToDefaultPosition()
            player.prepare()
            return
        }
        val position = player.currentPosition
        if (video != null && video.playback is Playback.Plain && isRefused(error)) {
            // A plain address the server refused: before playback began, once more with a fresh answer;
            // later (or again) the address is cut off for good, so tell the backend and play over SABR.
            val early = position < 5_000 && plainStartRetries < 1
            if (early) plainStartRetries++ else {
                plainBlocked += video.videoId
                scope.launch(Dispatchers.IO) { env?.backend?.reportPlain(video.videoId, "cutoff") }
            }
            log("plain stream refused at $position ms; ${if (early) "asking again" else "SABR from now on"}")
            reload(video.videoId, position)
            return
        }
        if (video != null) {
            val sessionAlive = (video.playback as? Playback.Sabr)?.session?.hasFailed != true
            when (val action = recovery.onError(RecoveryPolicy.isNetworkError(error.errorCode) && sessionAlive, System.currentTimeMillis())) {
                is Recovery.Resume -> {
                    // The connection dropped or switched: the session is intact, prepare the player again.
                    log("resuming at $position ms in ${action.waitMs} ms")
                    resumeJob?.cancel()
                    recoverAtMs = position
                    resumeJob = scope.launch {
                        delay(action.waitMs)
                        ownSeekTo(recoverAtMs)
                        player.prepare()
                    }
                    return
                }
                Recovery.Reload -> {
                    // New addresses, a new session, the same position.
                    log("recovering at $position ms")
                    reload(video.videoId, position)
                    return
                }
                Recovery.GiveUp -> Unit
            }
        }
        val failure = PlayerFailure.from(error.cause ?: error)
        _state.update { it.copy(phase = Phase.FAILED, failure = failure) }
    }

    /** The same video loaded anew after a failure: one that was paused stays paused. */
    private fun reload(videoId: String, position: Long) {
        val paused = !player.playWhenReady
        start(videoId, position)
        if (paused) pausedWhileLoading = true
    }

    /** An HTTP 403 or 410 from the stream address: the signed address is no longer accepted. */
    private fun isRefused(error: PlaybackException): Boolean {
        var cause: Throwable? = error.cause
        while (cause != null) {
            if (cause is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException && cause.responseCode in setOf(403, 410)) return true
            cause = cause.cause
        }
        return false
    }

    private fun reportProgress(force: Boolean) {
        val video = loaded?.takeIf { !it.isLive } ?: return
        val now = System.currentTimeMillis()
        if (!force && now - lastProgressMs < 10_000) return
        lastProgressMs = now
        env?.onProgress?.invoke(video.videoId, player.currentPosition, video.durationMs)
    }

    private fun ensureService() {
        runCatching { app.startService(Intent(app, PlaybackService::class.java)) }
            .onFailure { log("could not start the playback service: ${it.message}") }
    }

    /** [keepItem] leaves the old video in the player, paused, for the next source to replace: see [replacing]. */
    private fun release(keepItem: Boolean = false) {
        loading?.cancel()
        metadataJob?.cancel()
        captionsJob?.cancel()
        // Work waiting for the old video's first frame goes with it, or it would run after the player closed.
        main.removeCallbacks(deferCap)
        deferred.clear()
        if (loaded != null) log(metrics.summary())
        skipJob?.cancel()
        skipper = null
        poll?.cancel()
        resumeJob?.cancel()
        (loaded?.playback as? Playback.Sabr)?.session?.close()
        loaded = null
        _skipOffer.value = null
        if (!keepItem) clearPlayer()
        else if (player.mediaItemCount > 0) {
            replacing = true
            player.pause()
        }
    }

    private fun clearPlayer() {
        replacing = false
        player.stop()
        player.clearMediaItems()
    }

    /**
     * The viewer dismissed the picture-in-picture window (its X): the video pauses and the media session and its
     * notification go, as they do in the YouTube app. The video stays loaded, paused where it was; playing it again
     * brings the session back.
     */
    fun pauseAndDropSession() {
        pause()
        reportProgress(force = true)
        app.stopService(Intent(app, PlaybackService::class.java))
    }

    /**
     * What the previous and next buttons of the media notification, the lock screen and a headset do: the screen sets it
     * while it is up (the queue's neighbours, or the video that autoplay would open), null leaves them to restart and nothing.
     */
    @Volatile var skips: MediaSkips? = null

    /** The player as the media session sees it: with previous and next, which the queue and autoplay answer. */
    val sessionPlayer: Player get() = session

    @Volatile private var chapterTitle: String? = null
    private val session: SessionPlayer by lazy {
        SessionPlayer(
            player, { chapterTitle }, replacing = { replacing },
            onPlayPause = { play -> if (play) pausedWhileLoading = false else notePause() },
        ) { skips }
    }

    /** Follows the chapter of the position: the session's title changes with it, and only then. */
    private fun followChapter(positionMs: Long) {
        val title = _state.value.chapters.at(positionMs)?.title
        if (title == chapterTitle) return
        chapterTitle = title
        session.chapterChanged()
    }

    /** Ends playback and the notification; the screen calls it when the viewer leaves the video. */
    fun stop() {
        reportProgress(force = true)
        release()
        framesJob?.cancel()
        framesFor = null
        _frames.value = null
        _captions.value = null
        _state.value = PlayerUiState()
        choices = null
        chosenSpeed = null
        short = false
        // The end of a video that is not there any more; a timer in minutes runs on.
        if (sleepTimer.state.value == Sleep.EndOfVideo) sleepTimer.set(Sleep.Off)
        resumeOnUncover = false
        letSleep()
        app.stopService(Intent(app, PlaybackService::class.java))
    }

    companion object {
        /** Where a load starts. A live starts at its edge: a place in its window means nothing once the window has moved. */
        internal fun startPosition(isLive: Boolean, requestedMs: Long, lateMs: Long?): Long =
            if (isLive) C.TIME_UNSET else if (requestedMs == 0L) lateMs ?: 0L else requestedMs

        /**
         * A debuggable build with `files/<name>` present changes how it plays, to measure against: `debug-baseline` plays
         * as the app did before the buffer and plain-stream work, `debug-no-plain` only skips the plain streams.
         */
        private fun debugFlag(app: Application, name: String): Boolean =
            (app.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0 && java.io.File(app.filesDir, name).exists()

        @SuppressLint("StaticFieldLeak")
        @Volatile
        private var instance: PlaybackController? = null

        fun get(context: Context): PlaybackController =
            instance ?: synchronized(this) {
                instance ?: PlaybackController(context.applicationContext as Application).also { instance = it }
            }
    }
}
