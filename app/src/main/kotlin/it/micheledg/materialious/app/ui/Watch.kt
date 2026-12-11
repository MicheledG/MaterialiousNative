package it.micheledg.materialious.app.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.Box
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.fillMaxSize
import it.micheledg.materialious.app.data.ProfileScope
import it.micheledg.materialious.data.DataServices
import it.micheledg.materialious.data.HistoryRepository
import it.micheledg.materialious.data.VideoRef
import it.micheledg.materialious.ui.VideoActions
import it.micheledg.materialious.watch.WatchRoute
import kotlinx.coroutines.launch
import it.micheledg.materialious.app.debugReplay
import it.micheledg.materialious.network.SyncedSettings
import it.micheledg.materialious.player.PlayerEnvironment
import it.micheledg.materialious.player.captions.CaptionRules
import it.micheledg.materialious.player.ui.PlayerScreen
import it.micheledg.materialious.sabr.FormatPreferences

/** What the player needs for one video of this profile: its backend session, caption rules and quality. */
fun playerEnvironment(
    scope: ProfileScope,
    settings: SyncedSettings,
    files: java.io.File? = null,
    onProgress: ((videoId: String, positionMs: Long, durationMs: Long) -> Unit)? = null,
): PlayerEnvironment {
    val base = FormatPreferences(
        maxHeight = settings.defaultQuality ?: 720,
        videoCodecPrefixes = listOf("avc1", "vp09"),
        audioCodecPrefixes = listOf("mp4a", "opus"),
    )
    val rules = CaptionRules.fromJson(settings.captionRules)
    val autoMax = maxOf(1080, settings.defaultQuality ?: 0)
    return if (files == null) {
        PlayerEnvironment(backend = scope.backend, captionRules = rules, formatPreferences = base, autoMaxHeight = autoMax, onProgress = onProgress)
    } else {
        debugReplay(PlayerEnvironment(backend = scope.backend, captionRules = rules, formatPreferences = base, autoMaxHeight = autoMax, onProgress = onProgress), files)
    }
}

@Composable
fun WatchHost(scope: ProfileScope, settings: SyncedSettings, services: DataServices, videoId: String, actions: VideoActions, onBack: () -> Unit, startSeconds: Int = 0) {
    val files = LocalContext.current.filesDir
    // The reference the history records progress against: known once the details arrive.
    val recorder = remember(scope, videoId, settings.savePlaybackPosition) { ProgressRecorder(scope.coroutines, services.history, saveProgress = settings.savePlaybackPosition) }
    val environment = remember(scope, settings.captionRules, settings.defaultQuality, recorder) {
        playerEnvironment(scope, settings, if (it.micheledg.materialious.BuildConfig.DEBUG) files else null, recorder::onProgress)
    }
    // Where the history says this video was left; the player starts once that is known (or after a short wait).
    val resume by produceState<Long?>(if (settings.savePlaybackPosition && startSeconds == 0) null else startSeconds * 1000L, videoId, settings.savePlaybackPosition, startSeconds) {
        value = if (startSeconds > 0) startSeconds * 1000L else if (!settings.savePlaybackPosition) 0L else withTimeoutOrNull(RESUME_WAIT_MS) {
            runCatching { services.history.of(listOf(videoId)).firstOrNull() }.getOrNull()?.let { resumeMillis(it.progress, it.lengthSeconds) }
        } ?: 0L
    }
    val start = resume
    if (start == null) { Box(Modifier.fillMaxSize()); return }
    PlayerScreen(videoId = videoId, environment = environment, modifier = Modifier.fillMaxSize(), startPositionMs = start, onBack = onBack) {
        WatchRoute(services, videoId, actions, Modifier.weight(1f), onLoaded = recorder::known)
    }
}

private const val RESUME_WAIT_MS = 2_500L

/** Where to start a video the history knows: its saved second, or the beginning when that is near either end. */
fun resumeMillis(progressSeconds: Int, lengthSeconds: Int): Long =
    if (progressSeconds < 5 || (lengthSeconds > 0 && progressSeconds >= lengthSeconds - 10)) 0L else progressSeconds * 1000L

/** Writes how far a video was watched to the history, once its details say what to call it. */
class ProgressRecorder(
    private val coroutines: kotlinx.coroutines.CoroutineScope,
    private val history: HistoryRepository,
    /** False when the profile does not keep playback positions: the video still enters the history. */
    private val saveProgress: Boolean = true,
) {
    @Volatile private var ref: VideoRef? = null

    fun known(ref: VideoRef) {
        this.ref = ref
        coroutines.launch { runCatching { history.recordOpened(ref) } }
    }

    fun onProgress(videoId: String, positionMs: Long, durationMs: Long) {
        val ref = ref?.takeIf { it.videoId == videoId } ?: return
        if (!saveProgress || positionMs < 5_000) return
        coroutines.launch { runCatching { history.record(ref.copy(lengthSeconds = if (durationMs > 0) (durationMs / 1000).toInt() else ref.lengthSeconds), (positionMs / 1000).toInt()) } }
    }
}
