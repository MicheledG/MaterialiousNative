package it.micheledg.materialious.app.ui

import it.micheledg.materialious.ui.SHORT_ASPECT
import androidx.compose.foundation.background
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.graphics.Brush
import it.micheledg.materialious.ui.VideoLikes
import androidx.compose.material.icons.filled.SmartDisplay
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.automirrored.filled.Comment
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import it.micheledg.materialious.R
import it.micheledg.materialious.ui.ChannelAvatar
import it.micheledg.materialious.ui.Placeholder
import it.micheledg.materialious.ui.Thumbnail
import it.micheledg.materialious.ui.VideoActions
import it.micheledg.materialious.ui.VideoCardModel
import it.micheledg.materialious.ui.ShareLinks
import it.micheledg.materialious.ui.shareText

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
    /** The sound is off; [onMuted] flips it. */
    muted: Boolean = false,
    onMuted: () -> Unit = {},
    /** Null leaves the Like button out. */
    likes: VideoLikes? = null,
    /** The comments of a Short, drawn as a sheet over the page; null leaves the comments button out. */
    comments: (@Composable (videoId: String, onDismiss: () -> Unit) -> Unit)? = null,
    /** Opens with the comments of the first page shown (a preview). */
    commentsOpen: Boolean = false,
    /** Puts a back arrow at the top; null where Shorts is a tab. */
    onBack: (() -> Unit)? = null,
    /** Told which Short is in view, once the swipe has come to rest. */
    onShown: (it.micheledg.materialious.data.VideoRef) -> Unit = {},
) {
    if (shorts.isEmpty()) { Placeholder(stringResource(R.string.shorts_empty), icon = Icons.Filled.SmartDisplay); return }
    val pager = rememberPagerState(initialPage = initialPage.coerceIn(0, shorts.lastIndex)) { shorts.size }
    LaunchedEffect(pager, shorts.size) {
        snapshotFlow { pager.settledPage }.collect { if (it >= shorts.size - 3) onLoadMore() }
    }
    val shown by rememberUpdatedState(onShown)
    shorts.getOrNull(pager.settledPage)?.ref?.let { ref -> LaunchedEffect(ref.videoId) { shown(ref) } }
    val context = LocalContext.current
    var commentsOf by rememberSaveable { mutableStateOf(if (commentsOpen) shorts[initialPage.coerceIn(0, shorts.lastIndex)].videoId else null) }
    VerticalPager(pager, modifier.fillMaxSize().background(Color.Black), beyondViewportPageCount = 0, key = { shorts[it].videoId }) { page ->
        val short = shorts[page]
        val share = { (actions.onShare ?: { r -> shareText(context, ShareLinks.short(r.videoId), r.title) })(short.ref) }
        // A window wider than a page of a Short (a tablet) keeps the picture 9:16 in the middle, with the buttons beside it.
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val column = maxWidth > maxHeight * (SHORT_ASPECT * 1.25f)
            val buttonColors = IconButtonDefaults.iconButtonColors(containerColor = Color.Black.copy(alpha = 0.45f), contentColor = Color.White)
            val buttons: @Composable (Modifier) -> Unit = { m ->
                Column(m, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    likes?.let { l ->
                        val liked by l.liked.collectAsState()
                        val on = short.videoId in liked
                        IconButton(onClick = { l.onToggle(short.ref) }, colors = buttonColors, modifier = Modifier.semantics { selected = on }) {
                            Icon(if (on) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp, contentDescription = stringResource(it.micheledg.materialious.watch.R.string.like))
                        }
                    }
                    IconButton(onClick = share, colors = buttonColors) {
                        Icon(Icons.Filled.Share, contentDescription = stringResource(it.micheledg.materialious.ui.R.string.share))
                    }
                    comments?.let {
                        IconButton(onClick = { commentsOf = short.videoId }, colors = buttonColors) {
                            Icon(Icons.AutoMirrored.Filled.Comment, contentDescription = stringResource(R.string.short_comments))
                        }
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
                // Over the picture: a veil that darkens towards the foot, so white text reads on any video.
                Column(
                    // Clear of the progress line along the foot of the picture.
                    Modifier.align(Alignment.BottomStart).padding(bottom = SHORT_LINE_CLEARANCE).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f)))).padding(start = 12.dp, top = 40.dp, end = if (column) 12.dp else 64.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(Modifier.clickable { actions.onOpenChannel(short.channelId) }, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        ChannelAvatar(short.avatarUrl, short.channelId, short.channel, 32.dp, onCard = true)
                        Text(short.channel, color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(short.title, color = Color.White, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                onBack?.let {
                    IconButton(onClick = it, modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(4.dp), colors = buttonColors) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                }
                if (!column) buttons(Modifier.align(Alignment.BottomEnd).padding(end = 4.dp, bottom = 12.dp + SHORT_LINE_CLEARANCE))
                IconButton(onClick = onMuted, modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(4.dp), colors = buttonColors) {
                    Icon(
                        if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = stringResource(if (muted) R.string.short_unmute else R.string.short_mute),
                    )
                }
            }
            if (column) {
                // Right of the picture, at its bottom, where the thumb rests.
                val picture = maxHeight * SHORT_ASPECT
                buttons(Modifier.align(Alignment.BottomCenter).offset(x = picture / 2 + 36.dp).padding(bottom = 12.dp))
            }
        }
    }
    val open = commentsOf
    if (open != null && comments != null) comments(open) { commentsOf = null }
}

/** The height the progress line takes along the foot of the picture. */
private val SHORT_LINE_CLEARANCE = 4.dp
