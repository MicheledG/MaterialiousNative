package it.micheledg.materialious.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import it.micheledg.materialious.app.link.YouTubeLink
import it.micheledg.materialious.player.ui.PlayerPosition
import it.micheledg.materialious.player.ui.PlayerSheetState

/** What is saved of the open video. The position is the history's. */
private data class OpenVideo(val videoId: String, val playlistId: String?, val at: String?, val minimised: Boolean)

private val OpenVideoSaver = listSaver<OpenVideo?, String?>(
    save = { v -> if (v == null) emptyList() else listOf(v.videoId, v.playlistId, v.at, v.minimised.toString()) },
    restore = { if (it.isEmpty()) null else OpenVideo(it[0]!!, it[1], it[2], it[3].toBoolean()) },
)

/**
 * Keeps the open video for a process killed in the background and, once [ready], puts it back with [NowPlaying.restore].
 * A video asked for by an [incoming] link takes its place; with any other link it comes back as the bar.
 */
@Composable
fun KeepOpenVideo(playing: NowPlaying, sheet: PlayerSheetState, ready: Boolean, incoming: () -> YouTubeLink?) {
    var saved by rememberSaveable(stateSaver = OpenVideoSaver) { mutableStateOf<OpenVideo?>(null) }
    // The one to put back; while it waits, what is saved is left as it is.
    var waiting by remember { mutableStateOf(saved) }
    LaunchedEffect(ready) {
        val video = waiting ?: return@LaunchedEffect
        if (!ready) return@LaunchedEffect
        val link = incoming()
        if (link !is YouTubeLink.Video) playing.restore(video.videoId, video.playlistId, video.at, video.minimised || link != null)
        waiting = null
    }
    val now = playing.target?.let { OpenVideo(it.videoId, playing.queue?.playlistId, playing.queue?.at, sheet.position == PlayerPosition.Minimized) }
    // Something opened while the one saved was still waiting replaces it.
    SideEffect {
        if (now != null) waiting = null
        if (waiting == null) saved = now
    }
}
