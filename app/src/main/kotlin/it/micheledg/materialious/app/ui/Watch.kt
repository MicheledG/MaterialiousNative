package it.micheledg.materialious.app.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
    val recorder = remember(scope, videoId) { ProgressRecorder(scope.coroutines, services.history) }
    val environment = remember(scope, settings.captionRules, settings.defaultQuality, recorder) {
        playerEnvironment(scope, settings, if (it.micheledg.materialious.BuildConfig.DEBUG) files else null, recorder::onProgress)
    }
    PlayerScreen(videoId = videoId, environment = environment, modifier = Modifier.fillMaxSize(), onBack = onBack, startPositionMs = startSeconds * 1000L) {
        WatchRoute(services, videoId, actions, Modifier.weight(1f), onLoaded = recorder::known)
    }
}

/** Writes how far a video was watched to the history, once its details say what to call it. */
class ProgressRecorder(private val coroutines: kotlinx.coroutines.CoroutineScope, private val history: HistoryRepository) {
    @Volatile private var ref: VideoRef? = null

    fun known(ref: VideoRef) {
        this.ref = ref
        coroutines.launch { runCatching { history.recordOpened(ref) } }
    }

    fun onProgress(videoId: String, positionMs: Long, durationMs: Long) {
        val ref = ref?.takeIf { it.videoId == videoId } ?: return
        if (positionMs < 5_000) return
        coroutines.launch { runCatching { history.record(ref.copy(lengthSeconds = if (durationMs > 0) (durationMs / 1000).toInt() else ref.lengthSeconds), (positionMs / 1000).toInt()) } }
    }
}
