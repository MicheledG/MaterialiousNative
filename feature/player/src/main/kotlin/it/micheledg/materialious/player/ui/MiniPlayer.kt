package it.micheledg.materialious.player.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import it.micheledg.materialious.player.Phase
import it.micheledg.materialious.player.PlayerUiState
import it.micheledg.materialious.player.R

/**
 * What the minimised player shows beside the video: the title and channel, play or pause, close, and the thin progress line
 * under it all. The video itself is the sheet's (it is the same picture, moving); this leaves the room for it on the left.
 */
@Composable
internal fun MiniPlayerBar(player: Player, state: PlayerUiState, onClose: () -> Unit, modifier: Modifier = Modifier, queued: Int = 0, onRetry: () -> Unit = {}) {
    val playerSnapshot by rememberPlayerSnapshot(player)
    val snapshot = playerSnapshot.during(state.phase)
    val failed = state.phase == Phase.FAILED
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(MINI_VIDEO_HEIGHT), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.width(MINI_VIDEO_WIDTH))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(state.title.orEmpty(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (failed) Text(stringResource(failureTitle(state.failure)), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.error)
                else state.author?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            if (queued > 0) {
                BadgedBox(badge = { Badge { Text("$queued") } }, modifier = Modifier.padding(horizontal = 8.dp)) {
                    Icon(Icons.AutoMirrored.Filled.PlaylistPlay, contentDescription = stringResource(R.string.queue))
                }
            }
            if (failed) {
                if (state.failure?.retryable != false) IconButton(onClick = onRetry) { Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.try_again)) }
            } else if (snapshot.isBuffering) {
                Box(Modifier.padding(12.dp)) { CircularProgressIndicator(Modifier.width(24.dp).aspectRatio(1f)) }
            } else {
                IconButton(onClick = {
                    when {
                        snapshot.ended -> { player.seekTo(0); player.play() }
                        snapshot.playWhenReady -> player.pause()
                        else -> player.play()
                    }
                }) {
                    Icon(
                        when { snapshot.ended -> Icons.Filled.Replay; snapshot.playWhenReady -> Icons.Filled.Pause; else -> Icons.Filled.PlayArrow },
                        contentDescription = stringResource(when { snapshot.ended -> R.string.replay; snapshot.playWhenReady -> R.string.pause; else -> R.string.play }),
                    )
                }
            }
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.close)) }
        }
        if (snapshot.durationMs > 0) {
            LinearProgressIndicator(
                progress = { (snapshot.positionMs.toFloat() / snapshot.durationMs).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(MINI_HEIGHT - MINI_VIDEO_HEIGHT), gapSize = 0.dp, drawStopIndicator = {},
            )
        }
    }
}
