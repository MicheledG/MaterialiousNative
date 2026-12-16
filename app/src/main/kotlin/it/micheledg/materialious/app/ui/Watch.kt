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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import it.micheledg.materialious.player.captions.CaptionRules
import it.micheledg.materialious.player.ui.PlayerScreen
import it.micheledg.materialious.player.ui.PlayerSheetState
import it.micheledg.materialious.player.ui.SheetDock
import androidx.compose.runtime.LaunchedEffect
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
            size = subtitle?.get("fontSize")?.jsonPrimitive?.doubleOrNull ?: 3.0,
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
data class WatchTarget(val videoId: String, val startSeconds: Int = 0)

/**
 * The player of the open video: one [PlayerScreen] for as long as a video is up, whether it fills the page or is the bar. A
 * related video or another one from the feed is a new [target] for the same screen, so the picture is never rebuilt.
 */
@Composable
fun WatchHost(
    scope: ProfileScope,
    settings: SyncedSettings,
    services: DataServices,
    target: WatchTarget,
    sheet: PlayerSheetState,
    dock: SheetDock,
    actions: VideoActions,
    onClose: () -> Unit,
    /** The playlist the video came from, read; null when it was not opened from one. */
    queue: QueueData? = null,
    /** Opens a video of the queue without leaving it. */
    onQueueOpen: (String) -> Unit = {},
    /** How the playlist plays: shuffled, repeating. */
    play: PlayQueue? = null,
    onQueueShuffle: (() -> Unit)? = null,
    onQueueRepeat: (() -> Unit)? = null,
    /** Asks the player to show its queue sheet; every change of the number is a request. */
    queueRequest: Int = 0,
    /** Sends the open video to a TV from a second; null leaves the entry out of the player menu. */
    onPlayOnTv: ((videoId: String, seconds: Int) -> Unit)? = null,
) {
    val watchLaterName = androidx.compose.ui.res.stringResource(it.micheledg.materialious.R.string.you_watch_later)
    val latestQueue by rememberUpdatedState(queue)
    val upNext by scope.userQueue.items.collectAsState()
    val latestPlay by rememberUpdatedState(play)
    val latestQueueOpen by rememberUpdatedState(onQueueOpen)
    val files = LocalContext.current.filesDir
    val local by scope.localPrefs.values.collectAsState(LocalValues())
    val context = LocalContext.current
    val latestActions by rememberUpdatedState(actions)
    // The player starts at once. The history's saved position is asked in parallel: when it lands before the
    // player is given its source it is the load's start position, after that a seek (only while the viewer has
    // played under 4 s and has not sought). History writes wait for it, up to 15 s, so a 0 never replaces it.
    var started by remember { mutableStateOf<Started?>(null) }
    val saveGate = remember(target) { SaveGate() }
    var lateResumedMs by remember(target) { mutableStateOf(0L) }
    val controller = remember(context) { it.micheledg.materialious.player.PlaybackController.get(context) }
    LaunchedEffect(target, settings.savePlaybackPosition) {
        controller.startup.begin(target.videoId)
        val fromLink = target.startSeconds > 0
        started = Started(target.videoId, if (fromLink) target.startSeconds * 1000L else 0L, resumed = false)
        if (fromLink || !settings.savePlaybackPosition) { saveGate.settle(); return@LaunchedEffect }
        scope.coroutines.launch {
            val ms = runCatching { services.history.of(listOf(target.videoId)).firstOrNull() }.getOrNull()?.let { resumeMillis(it.progress, it.lengthSeconds) } ?: 0L
            controller.startup.mark("history-ready")
            saveGate.settle()
            if (ms > 0 && withContext(Dispatchers.Main) { controller.resumeAt(target.videoId, ms) }) lateResumedMs = ms
        }
    }
    val (videoId, start, resumed) = started ?: run { Box(Modifier.fillMaxSize()); return }
    // The title and channel the details give, for the bar when the player has none.
    val position = it.micheledg.materialious.ui.LocalPlaybackPosition.current
    var known by remember(videoId) { mutableStateOf<VideoRef?>(null) }
    // The reference the history records progress against: known once the details arrive.
    val recorder = remember(scope, videoId, settings.savePlaybackPosition) { ProgressRecorder(scope.coroutines, services.history, saveProgress = settings.savePlaybackPosition, position = position, gate = saveGate) { ref, watched, duration ->
        scope.feedEngine.recordWatch(ref.authorId, ref.title, watched, duration)
    } }
    androidx.compose.runtime.DisposableEffect(recorder) { onDispose { recorder.finish() } }
    val environment = remember(scope, services, videoId, settings, local, recorder) {
        playerEnvironment(
            scope, settings, if (it.micheledg.materialious.BuildConfig.DEBUG) files else null, recorder::onProgress, local,
            playsOn = { latestQueue?.next(videoId, latestPlay) != null || scope.userQueue.items.value.isNotEmpty() },
            artwork = { id -> "${services.instance.trimEnd('/')}/vi/$id/hqdefault.jpg" },
            storyboards = { id -> services.invidious.storyboards(id) },
            // The same choice as onEnded, for the card that names it.
            nextUp = {
                scope.userQueue.items.value.firstOrNull()?.let { QueueEntry(it.videoId, it.title, it.author) }
                    ?: latestQueue?.next(videoId, latestPlay)?.let { QueueEntry(it.videoId, it.title, it.author) }
                    ?: services.invidious.video(videoId).recommendedVideos.firstOrNull { it.videoId != videoId }?.let { QueueEntry(it.videoId, it.title, it.author) }
            },
            // Autoplay: the first related video that is not this one, as the watch page lists them.
            onEnded = {
                // What the viewer queued by hand beats the playlist's next video and autoplay's suggestion.
                val queued = scope.userQueue.pop()
                val inQueue = if (queued == null) latestQueue?.next(videoId, latestPlay) else null
                if (queued != null) latestQueueOpen(queued.videoId)
                else if (inQueue != null) latestQueueOpen(inQueue.videoId)
                else scope.coroutines.launch {
                    val next = runCatching { services.invidious.video(videoId).recommendedVideos.firstOrNull { it.videoId != videoId } }.getOrNull()
                    if (next != null) withContext(Dispatchers.Main) { latestActions.onOpen(next.videoId) }
                }
            },
        )
    }
    val uq = scope.userQueue
    val playerQueue = (queue?.forPlayer(videoId, onOpen = onQueueOpen, titleOf = { t -> if (t == it.micheledg.materialious.data.WATCH_LATER_TITLE) watchLaterName else t }, play = play, onShuffle = onQueueShuffle, onRepeat = onQueueRepeat)).withUpNext(
        QueueEntry(videoId, known?.title.orEmpty(), known?.author.orEmpty()),
        upNext.map { QueueEntry(it.videoId, it.title, it.author) },
        onPlay = { i -> uq.takeThrough(i)?.let { latestQueueOpen(it.videoId) } },
        onRemove = uq::remove, onMoveUp = uq::moveUp, onClear = uq::clear,
    )
    var related by remember(videoId) { mutableStateOf<List<it.micheledg.materialious.data.VideoItem>>(emptyList()) }
    val endSuggestions = remember(related, services.instance) {
        if (related.size < 2) null else it.micheledg.materialious.player.EndSuggestions(
            items = related.take(4).map { v -> val m = it.micheledg.materialious.ui.VideoCardModel.from(v, services.instance); it.micheledg.materialious.player.EndSuggestion(v.videoId, v.title, v.author, m.thumbnailUrl) },
            onOpen = { id -> latestActions.onOpen(id) },
            thumbnail = { url, mod -> it.micheledg.materialious.ui.Thumbnail(url, mod) },
        )
    }
    PlayerScreen(
        videoId = videoId, environment = environment, sheet = sheet, dock = dock, modifier = Modifier.fillMaxSize(), startPositionMs = start, onClose = onClose,
        onShareAtTime = { seconds -> shareText(context, ShareLinks.video(videoId, seconds), null) },
        onPlayOnTv = onPlayOnTv?.let { send -> { seconds -> send(videoId, seconds) } },
        queueRequest = queueRequest,
        queue = playerQueue,
        endSuggestions = endSuggestions,
        resumedAtMs = if (resumed) start else lateResumedMs,
        fallbackTitle = known?.title, fallbackAuthor = known?.author,
        onAutoplayChanged = { on -> scope.coroutines.launch { val old = scope.settingsState.first(); scope.saveSettings(old, old.copy(autoplayNext = on)) } },
    ) {
        WatchRoute(services, videoId, actions, Modifier.weight(1f), onLoaded = { ref -> known = ref; recorder.known(ref) }, onRelated = { related = it }, onSeek = { ms -> it.micheledg.materialious.player.PlaybackController.get(context).skipTo(ms) })
    }
}

/** What the player starts a video with: where, and whether the history said so (the cue "Resumed at" is for that case only). */
private data class Started(val videoId: String, val positionMs: Long, val resumed: Boolean)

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
    private val onWatched: ((ref: VideoRef, watchedSeconds: Double, durationSeconds: Double) -> Unit)? = null,
) {
    @Volatile private var ref: VideoRef? = null
    @Volatile private var furthestMs = 0L
    @Volatile private var durationMs = 0L

    /** The viewer left the video: the engine hears how far it got. */
    fun finish() {
        val r = ref ?: return
        val duration = if (durationMs > 0) durationMs / 1000.0 else r.lengthSeconds.toDouble()
        onWatched?.invoke(r, furthestMs / 1000.0, duration)
        furthestMs = 0
    }

    fun known(ref: VideoRef) {
        this.ref = ref
        coroutines.launch { runCatching { history.recordOpened(ref) } }
    }

    fun onProgress(videoId: String, positionMs: Long, durationMs: Long) {
        position?.let { it.videoId = videoId; it.positionMs = positionMs }
        val ref = ref?.takeIf { it.videoId == videoId } ?: return
        if (positionMs > furthestMs) furthestMs = positionMs
        if (durationMs > 0) this.durationMs = durationMs
        if (!saveProgress || positionMs < 5_000 || gate?.isOpen == false) return
        coroutines.launch { runCatching { history.record(ref.copy(lengthSeconds = if (durationMs > 0) (durationMs / 1000).toInt() else ref.lengthSeconds), (positionMs / 1000).toInt()) } }
    }
}
