package it.micheledg.materialious.app.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.fillMaxSize
import it.micheledg.materialious.app.data.ProfileScope
import it.micheledg.materialious.data.DataServices
import it.micheledg.materialious.data.HistoryRepository
import it.micheledg.materialious.player.playback.SaveGate
import it.micheledg.materialious.data.VideoRef
import it.micheledg.materialious.ui.VideoActions
import it.micheledg.materialious.watch.WatchRoute
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import it.micheledg.materialious.app.debugReplay
import it.micheledg.materialious.network.SyncedSettings
import it.micheledg.materialious.player.CaptionStyle
import it.micheledg.materialious.settings.CaptionBackground
import it.micheledg.materialious.player.PlayerEnvironment
import it.micheledg.materialious.player.QueueEntry
import it.micheledg.materialious.player.withUpNext
import it.micheledg.materialious.player.PlayerPrefs
import it.micheledg.materialious.player.playback.SponsorBlockPrefs
import it.micheledg.materialious.app.data.LocalValues
import it.micheledg.materialious.ui.ShareLinks
import it.micheledg.materialious.ui.shareText
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import it.micheledg.materialious.player.captions.CaptionRules
import it.micheledg.materialious.player.ui.PlayerScreen
import it.micheledg.materialious.player.ui.PlayerSheetState
import it.micheledg.materialious.player.ui.SheetDock
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import it.micheledg.materialious.sabr.FormatPreferences

/** What the player needs for one video of this profile: its backend session, caption rules and quality. */
fun playerEnvironment(
    scope: ProfileScope,
    settings: SyncedSettings,
    files: java.io.File? = null,
    onProgress: ((videoId: String, positionMs: Long, durationMs: Long) -> Unit)? = null,
    local: LocalValues = LocalValues(),
    onEnded: (() -> Unit)? = null,
    playsOn: () -> Boolean = { false },
    artwork: ((String) -> String?)? = null,
    storyboards: (suspend (String) -> List<it.micheledg.materialious.network.Storyboard>)? = null,
    nextUp: (suspend () -> QueueEntry?)? = null,
): PlayerEnvironment {
    val base = FormatPreferences(
        maxHeight = settings.defaultQuality ?: 720,
        videoCodecPrefixes = listOf("avc1", "vp09"),
        audioCodecPrefixes = listOf("mp4a", "opus"),
    )
    val rules = CaptionRules.fromJson(settings.captionRules)
    val autoMax = maxOf(1080, settings.defaultQuality ?: 0)
    val env = PlayerEnvironment(
        backend = scope.backend, captionRules = rules, formatPreferences = base, autoMaxHeight = autoMax, onProgress = onProgress,
        prefs = playerPrefs(settings, local), onEnded = onEnded, nextUp = nextUp, playsOn = playsOn, artwork = artwork, storyboards = storyboards,
    )
    return if (files == null) env else debugReplay(env, files)
}

/** The playback settings of the profile the player honours: speed, autoplay, leaving behaviour, caption style, SponsorBlock. */
fun playerPrefs(settings: SyncedSettings, local: LocalValues): PlayerPrefs {
    val subtitle = settings.subtitleSettings?.let { runCatching { Json.parseToJsonElement(it).jsonObject }.getOrNull() }
    return PlayerPrefs(
        speed = settings.defaultPlaybackSpeed,
        autoplayNext = settings.autoplayNext,
        backgroundPlay = local.backgroundPlay,
        pictureInPicture = local.pictureInPicture,
        captionStyle = CaptionStyle(
            size = local.captionSize.fontSize,
            // The web's default of 0.8 lands on the app's own 0.75 (the YouTube app's box); only a deliberate step shows otherwise.
            background = CaptionBackground.nearest(subtitle?.get("backgroundOpacity")?.jsonPrimitive?.doubleOrNull ?: 0.75).opacity,
        ),
        sponsorBlock = if (!settings.sponsorBlock) null else SponsorBlockPrefs(
            url = settings.sponsorBlockUrl,
            categories = SponsorBlockPrefs.categoriesFrom(settings.sponsorBlockCategories),
            notify = settings.sponsorBlockDisplayToast,
        ),
    )
}

/** What the player is asked to play: a video and, when a link says so, the second to start at. */
data class WatchTarget(
    val videoId: String,
    val startSeconds: Int = 0,
    /** Put back after a killed process: it waits to be played, as the bar it was when [minimised]. */
    val paused: Boolean = false,
    val minimised: Boolean = false,
)

/**
 * The player of the open video: one [PlayerScreen] for as long as a video is up, whether it fills the page or is the bar. A
 * related video or another one from the feed is a new target of the same [playing], so the picture is never rebuilt.
 */
@Composable
fun WatchHost(
    scope: ProfileScope,
    settings: SyncedSettings,
    services: DataServices,
    playing: NowPlaying,
    sheet: PlayerSheetState,
    dock: SheetDock,
    actions: VideoActions,
    onClose: () -> Unit,
    /** Opens a video of the queue without leaving it. */
    onQueueOpen: (String) -> Unit = {},
    /** Asks the player to show its queue sheet; every change of the number is a request. */
    queueRequest: Int = 0,
    /** Sends the open video to a TV from a second; null leaves the entry out of the player menu. */
    onPlayOnTv: ((videoId: String, seconds: Int) -> Unit)? = null,
) {
    val target = playing.target ?: return
    val videoId = target.videoId
    val queue = playing.queued
    val play = playing.queue
    val watchLaterName = androidx.compose.ui.res.stringResource(it.micheledg.materialious.R.string.you_watch_later)
    val upNext by scope.userQueue.items.collectAsState()
    val files = LocalContext.current.filesDir
    val local by scope.localPrefs.values.collectAsState(LocalValues())
    val context = LocalContext.current
    val latestActions by rememberUpdatedState(actions)
    // The title and channel the details give, for the bar when the player has none.
    var known by remember(videoId) { mutableStateOf<VideoRef?>(null) }
    // Not tied to a video: the next one is loaded with it while the screen does not recompose.
    val environment = remember(scope, services, settings, local, playing) {
        playerEnvironment(
            scope, settings, if (it.micheledg.materialious.BuildConfig.DEBUG) files else null, playing::onProgress, local,
            playsOn = playing::playsOn,
            artwork = { id -> "${services.instance.trimEnd('/')}/vi/$id/hqdefault.jpg" },
            storyboards = { id -> services.invidious.storyboards(id) },
            nextUp = playing::nextUp,
            onEnded = playing::next,
        )
    }
    androidx.compose.runtime.SideEffect { playing.environment = environment }
    val uq = scope.userQueue
    val playerQueue = (queue?.takeIf { play != null }?.forPlayer(videoId, onOpen = onQueueOpen, titleOf = { t -> if (t == it.micheledg.materialious.data.WATCH_LATER_TITLE) watchLaterName else t }, play = play, onShuffle = playing::toggleShuffle, onRepeat = playing::cycleRepeat)).withUpNext(
        QueueEntry(videoId, known?.title.orEmpty(), known?.author.orEmpty()),
        upNext.map { QueueEntry(it.videoId, it.title, it.author) },
        onPlay = { i -> uq.takeThrough(i)?.let { onQueueOpen(it.videoId) } },
        onRemove = uq::remove, onMoveUp = uq::moveUp, onClear = uq::clear,
    )
    var related by remember(videoId) { mutableStateOf<List<it.micheledg.materialious.data.VideoItem>>(emptyList()) }
    val endSuggestions = remember(related, services.instance) {
        val playable = suggestionsAfter(videoId, related)
        if (playable.size < 2) null else it.micheledg.materialious.player.EndSuggestions(
            items = playable.take(4).map { v -> val m = it.micheledg.materialious.ui.VideoCardModel.from(v, services.instance); it.micheledg.materialious.player.EndSuggestion(v.videoId, v.title, v.author, m.thumbnailUrl) },
            onOpen = { id -> latestActions.onOpen(id) },
            thumbnail = { url, mod -> it.micheledg.materialious.ui.Thumbnail(url, mod) },
        )
    }
    var queueAsked by remember { mutableStateOf(0) }
    val queueName = androidx.compose.ui.res.stringResource(it.micheledg.materialious.player.R.string.queue)
    val playsNext = playerQueue?.let { q ->
        val byHand = q.upNext.firstOrNull()
        val entry = byHand ?: q.nextIndex?.let { q.entries[it] }
        entry?.takeIf { it.title.isNotBlank() }?.let { e ->
            it.micheledg.materialious.watch.PlaysNext(e.title, if (byHand != null) queueName else "${q.title} · ${q.nextIndex!! + 1}/${q.entries.size}") { queueAsked++ }
        }
    }
    PlayerScreen(
        videoId = videoId, environment = environment, sheet = sheet, dock = dock, modifier = Modifier.fillMaxSize(), startPositionMs = target.startSeconds * 1000L, startPaused = target.paused, onClose = onClose,
        onShareAtTime = { seconds -> shareText(context, ShareLinks.video(videoId, seconds), null) },
        onPlayOnTv = onPlayOnTv?.let { send -> { seconds -> send(videoId, seconds) } },
        queueRequest = queueRequest + queueAsked,
        queue = playerQueue,
        endSuggestions = endSuggestions,
        resumedAtMs = playing.resumedAtMs,
        fallbackTitle = known?.title, fallbackAuthor = known?.author,
        onAutoplayChanged = { on -> scope.coroutines.launch { val old = scope.settingsState.first(); scope.saveSettings(old, old.copy(autoplayNext = on)) } },
    ) {
        WatchRoute(services, videoId, actions, Modifier.weight(1f), onLoaded = { ref -> known = ref; playing.known(ref) }, onRelated = { related = it }, onSeek = { ms -> it.micheledg.materialious.player.PlaybackController.get(context).skipTo(ms) }, playsNext = playsNext)
    }
}

/** The app's one player, as [NowPlaying] drives it. */
class ControllerPort(private val controller: it.micheledg.materialious.player.PlaybackController) : PlayerPort {
    override fun begin(videoId: String) = controller.startup.begin(videoId)
    override fun play(environment: PlayerEnvironment, videoId: String, startPositionMs: Long) = controller.play(environment, videoId, startPositionMs)
    override fun jumpTo(videoId: String, positionMs: Long, own: Boolean) = controller.jumpTo(videoId, positionMs, own)
    override fun resumeAt(videoId: String, positionMs: Long) = controller.resumeAt(videoId, positionMs)
    override fun isLive(videoId: String) = controller.isLive(videoId)
    override fun flushProgress() = controller.flushProgress()
    override fun restart() = controller.player.seekTo(0)
    override val playWhenReady get() = controller.player.playWhenReady
    override fun repeatOne(on: Boolean) {
        controller.player.repeatMode = if (on) androidx.media3.common.Player.REPEAT_MODE_ONE else androidx.media3.common.Player.REPEAT_MODE_OFF
    }
    override var skips by controller::skips
    override val viewerSeeks get() = controller.viewerSeeks
}

/** The suggestions that can play on by themselves after [videoId]: one that has not started would only show an error. */
fun suggestionsAfter(videoId: String, related: List<it.micheledg.materialious.data.VideoItem>) = related.filter { it.videoId != videoId && !it.isUpcoming }

/** Where to start a video the history knows: its saved second, or the beginning when that is near either end. */
fun resumeMillis(progressSeconds: Int, lengthSeconds: Int): Long =
    if (progressSeconds < 5 || (lengthSeconds > 0 && progressSeconds >= lengthSeconds - 10)) 0L else progressSeconds * 1000L

/** Writes how far a video was watched to the history, once its details say what to call it. */
class ProgressRecorder(
    private val coroutines: kotlinx.coroutines.CoroutineScope,
    private val history: HistoryRepository,
    /** False when the profile does not keep playback positions: the video still enters the history. */
    private val saveProgress: Boolean = true,
    /** Told where the video is, for a Share that starts there. */
    private val position: it.micheledg.materialious.ui.PlaybackPosition? = null,
    /** Progress writes wait for it to open: the saved position is not known yet. */
    private val gate: SaveGate? = null,
    /** Told once, when the video is left, how many seconds of how many were watched: what the feed engine learns from. */
    private val clock: () -> Long = System::currentTimeMillis,
    private val onWatched: ((ref: VideoRef, watchedSeconds: Double, durationSeconds: Double) -> Unit)? = null,
) : WatchRecorder {
    @Volatile private var ref: VideoRef? = null
    @Volatile private var furthestMs = 0L
    @Volatile private var durationMs = 0L
    /** The second the history last took: a video left paused must not write over what another device watched since. */
    @Volatile private var written = -1
    /** The second being shown and when it was first: a write retried later still says that time. */
    private var reached: Pair<String, Int>? = null
    private var reachedAt = 0L
    /** The history was seen to have this video's row: found missing later, it was deleted. */
    @Volatile private var rowSeen = false
    @Volatile override var wroteAt = 0L
        private set

    /** The viewer left the video: the engine hears how far it got. */
    override fun finish() {
        val r = ref ?: return
        val duration = if (durationMs > 0) durationMs / 1000.0 else r.lengthSeconds.toDouble()
        onWatched?.invoke(r, furthestMs / 1000.0, duration)
        furthestMs = 0
    }

    override val hasDetails: Boolean get() = ref != null

    override fun known(ref: VideoRef) {
        this.ref = ref
        // Not later than the first position, or that one would be taken for older than the row.
        val at = reachedAt.takeIf { it > 0 } ?: clock()
        coroutines.launch { runCatching { history.recordOpened(ref, at) }.onSuccess { rowSeen = true } }
    }

    override fun onProgress(videoId: String, positionMs: Long, durationMs: Long, unlessNewerThan: Long) {
        position?.let { it.videoId = videoId; it.positionMs = positionMs }
        val second = (positionMs / 1000).toInt()
        if (reached != videoId to second) { reached = videoId to second; reachedAt = clock() }
        val ref = ref?.takeIf { it.videoId == videoId } ?: return
        if (positionMs > furthestMs) furthestMs = positionMs
        if (durationMs > 0) this.durationMs = durationMs
        if (!saveProgress || positionMs < 5_000 || second == written || gate?.isOpen == false) return
        val seen = ref.copy(lengthSeconds = if (durationMs > 0) (durationMs / 1000).toInt() else ref.lengthSeconds)
        val at = reachedAt
        // The row this one wrote is not another device's.
        val newest = maxOf(unlessNewerThan, wroteAt)
        coroutines.launch { runCatching { history.record(seen, second, at, rowSeen, minOf(at, newest)) }.onSuccess { wrote -> written = second; rowSeen = true; if (wrote) wroteAt = at } }
    }
}
