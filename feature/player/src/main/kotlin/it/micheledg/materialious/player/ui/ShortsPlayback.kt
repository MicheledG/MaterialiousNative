package it.micheledg.materialious.player.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import it.micheledg.materialious.player.PlaybackController
import it.micheledg.materialious.player.PlayerEnvironment
import it.micheledg.materialious.player.R

/**
 * Held for as long as Shorts is on screen: the shared player loops the video it has, and it stops when Shorts goes
 * away. The pages come and go as the viewer swipes, so this lives above them.
 */
@Composable
fun ShortsSession() {
    val controller = PlaybackController.get(LocalContext.current)
    DisposableEffect(controller) {
        controller.player.repeatMode = Player.REPEAT_MODE_ONE
        onDispose {
            controller.player.repeatMode = Player.REPEAT_MODE_OFF
            controller.stop()
        }
    }
}

/** One Short on the shared player: it loads [videoId] when composed, a tap pauses and resumes. */
@Composable
fun ShortPlayer(environment: PlayerEnvironment, videoId: String, modifier: Modifier = Modifier) {
    val controller = PlaybackController.get(LocalContext.current)
    LaunchedEffect(videoId) { controller.play(environment, videoId) }
    val snapshot by rememberPlayerSnapshot(controller.player)
    Box(
        modifier.clickable(onClickLabel = null) { if (controller.player.playWhenReady) controller.player.pause() else controller.player.play() },
        contentAlignment = Alignment.Center,
    ) {
        PlayerSurface(player = controller.player, surfaceType = SURFACE_TYPE_SURFACE_VIEW, modifier = Modifier.fillMaxSize())
        if (!snapshot.playWhenReady) Icon(Icons.Filled.PlayArrow, contentDescription = stringResource(R.string.play), tint = Color.White, modifier = Modifier.size(72.dp))
    }
}
