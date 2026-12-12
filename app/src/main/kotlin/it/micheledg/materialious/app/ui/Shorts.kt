package it.micheledg.materialious.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import it.micheledg.materialious.R
import it.micheledg.materialious.ui.ChannelAvatar
import it.micheledg.materialious.ui.Placeholder
import it.micheledg.materialious.ui.Thumbnail
import it.micheledg.materialious.ui.VideoActions
import it.micheledg.materialious.ui.VideoCardModel
import it.micheledg.materialious.ui.shareVideo

/**
 * Shorts as in the YouTube app: one video fills the page, a swipe up brings the next, a swipe down the one before. Only
 * the page in view has the player ([player]); its neighbours show their picture. Near the end [onLoadMore] asks for more.
 */
@Composable
fun ShortsScreen(
    shorts: List<VideoCardModel>,
    actions: VideoActions,
    onLoadMore: () -> Unit,
    player: @Composable (videoId: String, Modifier) -> Unit,
    modifier: Modifier = Modifier,
    initialPage: Int = 0,
) {
    if (shorts.isEmpty()) { Placeholder(stringResource(R.string.shorts_empty)); return }
    val pager = rememberPagerState(initialPage = initialPage.coerceIn(0, shorts.lastIndex)) { shorts.size }
    LaunchedEffect(pager, shorts.size) {
        snapshotFlow { pager.settledPage }.collect { if (it >= shorts.size - 3) onLoadMore() }
    }
    val context = LocalContext.current
    VerticalPager(pager, modifier.fillMaxSize().background(Color.Black), beyondViewportPageCount = 0, key = { shorts[it].videoId }) { page ->
        val short = shorts[page]
        val share = { (actions.onShare ?: { r -> shareVideo(context, r) })(short.ref) }
        // A window wider than a page of a Short (a tablet) keeps the picture 9:16 in the middle, with the buttons beside it.
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val column = maxWidth > maxHeight * (SHORT_ASPECT * 1.25f)
            val buttonColors = IconButtonDefaults.iconButtonColors(containerColor = Color.Black.copy(alpha = 0.45f), contentColor = Color.White)
            val buttons: @Composable (Modifier) -> Unit = { m ->
                Column(m, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(onClick = share, colors = buttonColors) {
                        Icon(Icons.Filled.Share, contentDescription = stringResource(it.micheledg.materialious.ui.R.string.share))
                    }
                    actions.onAddToPlaylist?.let { add ->
                        IconButton(onClick = { add(short.ref) }, colors = buttonColors) {
                            Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = stringResource(R.string.save_short))
                        }
                    }
                }
            }
            Box(if (column) Modifier.align(Alignment.Center).fillMaxHeight().aspectRatio(SHORT_ASPECT) else Modifier.fillMaxSize()) {
                if (page == pager.settledPage) player(short.videoId, Modifier.fillMaxSize())
                else Thumbnail(short.thumbnailUrl, Modifier.fillMaxSize())
                // Over the picture: the same dark veil the player's controls use, so white text reads on any video.
                Column(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth(if (column) 1f else 0.8f).background(Color.Black.copy(alpha = 0.45f)).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(Modifier.clickable { actions.onOpenChannel(short.channelId) }, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        ChannelAvatar(short.avatarUrl, short.channel, 32.dp)
                        Text(short.channel, color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(short.title, color = Color.White, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (!column) buttons(Modifier.align(Alignment.BottomEnd).padding(end = 4.dp, bottom = 12.dp))
            }
            if (column) {
                // Right of the picture, at its bottom, where the thumb rests.
                val picture = maxHeight * SHORT_ASPECT
                buttons(Modifier.align(Alignment.BottomCenter).offset(x = picture / 2 + 36.dp).padding(bottom = 12.dp))
            }
        }
    }
}

/** A Short is a vertical picture, 9:16. */
private const val SHORT_ASPECT = 9f / 16f
