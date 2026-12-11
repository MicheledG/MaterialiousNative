package it.micheledg.materialious.player.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import androidx.compose.material3.LinearProgressIndicator
import it.micheledg.materialious.player.PlaybackController
import it.micheledg.materialious.player.PlayerUiState
import it.micheledg.materialious.player.R

/**
 * The minimised player: a stock surface with the video as a thumbnail, the title and channel,
 * play or pause, and close. A tap opens the watch page again, a swipe sideways or close stops the video.
 * It shows the one [PlaybackController] player, so nothing restarts when it opens or closes.
 */
@Composable
fun MiniPlayer(onExpand: () -> Unit, onClose: () -> Unit, backgroundPlay: Boolean, modifier: Modifier = Modifier) {
    val controller = PlaybackController.get(LocalContext.current)
    val state by controller.state.collectAsState()
    val upNext by controller.upNext.collectAsState()
    // No countdown to run here; the next video is not opened behind the viewer's back.
    LaunchedEffect(upNext) { if (upNext) controller.cancelAutoplay() }
    LeaveBehaviour(backgroundPlay, androidx.activity.compose.LocalActivity.current) { controller.player.pause() }
    MiniPlayerBar(controller.player, state, onExpand, onClose, modifier)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MiniPlayerBar(player: Player, state: PlayerUiState, onExpand: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val snapshot by rememberPlayerSnapshot(player)
    val closed = remember { booleanArrayOf(false) }
    val dismiss = rememberSwipeToDismissBoxState(confirmValueChange = { value ->
        if (value != SwipeToDismissBoxValue.Settled && !closed[0]) {
            closed[0] = true
            onClose()
        }
        value != SwipeToDismissBoxValue.Settled
    })
    SwipeToDismissBox(dismiss, backgroundContent = {}, modifier = modifier) {
        Surface(tonalElevation = 3.dp, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column {
                Row(Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.expand_player), onClick = onExpand), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(112.dp).aspectRatio(16f / 9f).background(Color.Black)) {
                        VideoFrame(snapshot.videoAspect, FrameMode.FIT, Modifier.matchParentSize()) {
                            PlayerSurface(player = player, surfaceType = SURFACE_TYPE_SURFACE_VIEW, modifier = Modifier.matchParentSize())
                        }
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(state.title.orEmpty(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        state.author?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                    if (snapshot.isBuffering) {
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
                        modifier = Modifier.fillMaxWidth(), gapSize = 0.dp, drawStopIndicator = {},
                    )
                }
            }
        }
    }
}
