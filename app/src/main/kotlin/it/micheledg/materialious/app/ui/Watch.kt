package it.micheledg.materialious.app.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import it.micheledg.materialious.app.data.ProfileScope
import it.micheledg.materialious.app.debugReplay
import it.micheledg.materialious.network.SyncedSettings
import it.micheledg.materialious.player.PlayerEnvironment
import it.micheledg.materialious.player.captions.CaptionRules
import it.micheledg.materialious.player.ui.PlayerScreen
import it.micheledg.materialious.sabr.FormatPreferences

/** What the player needs for one video of this profile: its backend session, caption rules and quality. */
fun playerEnvironment(scope: ProfileScope, settings: SyncedSettings, files: java.io.File? = null): PlayerEnvironment {
    val base = FormatPreferences(
        maxHeight = settings.defaultQuality ?: 720,
        videoCodecPrefixes = listOf("avc1", "vp09"),
        audioCodecPrefixes = listOf("mp4a", "opus"),
    )
    val rules = CaptionRules.fromJson(settings.captionRules)
    val autoMax = maxOf(1080, settings.defaultQuality ?: 0)
    return if (files == null) {
        PlayerEnvironment(backend = scope.backend, captionRules = rules, formatPreferences = base, autoMaxHeight = autoMax)
    } else {
        debugReplay(PlayerEnvironment(backend = scope.backend, captionRules = rules, formatPreferences = base, autoMaxHeight = autoMax), files)
    }
}

@Composable
fun WatchHost(scope: ProfileScope, settings: SyncedSettings, videoId: String, onBack: () -> Unit) {
    val files = LocalContext.current.filesDir
    val environment = remember(scope, settings.captionRules, settings.defaultQuality) {
        playerEnvironment(scope, settings, if (it.micheledg.materialious.BuildConfig.DEBUG) files else null)
    }
    PlayerScreen(videoId = videoId, environment = environment, modifier = Modifier.fillMaxSize(), onBack = onBack)
}
