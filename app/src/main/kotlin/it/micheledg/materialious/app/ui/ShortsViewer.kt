package it.micheledg.materialious.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.paging.LoadState
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import it.micheledg.materialious.data.DataServices
import it.micheledg.materialious.data.VideoDetails
import it.micheledg.materialious.data.VideoItem
import it.micheledg.materialious.data.VideoRef
import it.micheledg.materialious.player.ui.DarkStatusBar
import it.micheledg.materialious.player.ui.ShortsSession
import it.micheledg.materialious.ui.VideoActions
import it.micheledg.materialious.ui.VideoCardModel
import it.micheledg.materialious.ui.VideoLikes
import it.micheledg.materialious.watch.VideoCommentsSheet
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow

private const val RETRY_AFTER_MS = 5_000L

/** The Shorts a viewer swipes through. */
sealed interface ShortsList {
    /** What a link points at is still being read. */
    data object Loading : ShortsList

    /** The Short a link named: those of the viewer's own channels follow it, as they come in. */
    data class Linked(val short: VideoItem) : ShortsList

    /** A row that is all there (the Shorts of Home). */
    data class Fixed(val shorts: List<VideoCardModel>) : ShortsList

    /** A list that goes on as it is swiped (a channel's Shorts tab); the pages already read are not asked for again. */
    class Paged(val shorts: Flow<PagingData<VideoItem>>) : ShortsList
}

/**
 * Shorts opened from a list, as in the YouTube app: the one picked fills the screen, over the bars of the app, and a
 * swipe goes on through the list it was picked from.
 */
@Composable
fun ShortsViewer(
    list: ShortsList, videoId: String, instance: String, actions: VideoActions, likes: VideoLikes?, services: DataServices?,
    onClose: () -> Unit, player: @Composable (videoId: String, Modifier) -> Unit, modifier: Modifier = Modifier,
    /** The Short in view, for the history. */
    onShown: (VideoRef) -> Unit = {},
    /** What a linked Short goes on with, and how to ask for more of it. */
    others: List<VideoItem> = emptyList(), onMoreOthers: () -> Unit = {},
) {
    BackHandler(onBack = onClose)
    // The touches that miss a button stay here: the page underneath is still there.
    Box(modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) {}.navigationBarsPadding(), contentAlignment = Alignment.Center) {
        when (list) {
            ShortsList.Loading -> {
                DarkStatusBar(androidx.activity.compose.LocalActivity.current, true)
                CircularProgressIndicator(color = Color.White)
            }
            is ShortsList.Linked -> {
                // Only added to: a list that puts itself in another order must not move the one on screen.
                var shorts by remember(list) { mutableStateOf(following(listOf(list.short), others)) }
                LaunchedEffect(list, others) { shorts = following(shorts, others) }
                Pages(shorts.map { VideoCardModel.from(it, instance) }, videoId, onMoreOthers, actions, likes, services, onClose, player, onShown)
            }
            is ShortsList.Fixed -> Pages(list.shorts, videoId, {}, actions, likes, services, onClose, player, onShown)
            is ShortsList.Paged -> {
                val items = list.shorts.collectAsLazyPagingItems()
                val shorts = remember(items.itemSnapshotList, instance) { items.itemSnapshotList.items.map { VideoCardModel.from(it, instance) }.distinctBy { it.videoId } }
                val failed = items.loadState.append is LoadState.Error
                // A page that failed is asked for again while the viewer is up: the swipe that would do it has nowhere to go.
                LaunchedEffect(items.loadState.append) { if (failed) { delay(RETRY_AFTER_MS); items.retry() } }
                // The pages come a moment after the first frame: drawn before, the pager would start at the top of the list.
                if (shorts.none { it.videoId == videoId }) CircularProgressIndicator(color = Color.White)
                // Reading the last item is what asks for the page after it.
                else Pages(shorts, videoId, { if (failed) items.retry() else if (items.itemCount > 0) items[items.itemCount - 1] }, actions, likes, services, onClose, player, onShown)
            }
        }
    }
}

@Composable
private fun Pages(
    shorts: List<VideoCardModel>, videoId: String, onLoadMore: () -> Unit, actions: VideoActions, likes: VideoLikes?, services: DataServices?,
    onClose: () -> Unit, player: @Composable (videoId: String, Modifier) -> Unit, onShown: (VideoRef) -> Unit,
) {
    var muted by rememberSaveable { mutableStateOf(false) }
    ShortsSession(muted)
    ShortsScreen(
        shorts, actions, onLoadMore, player, initialPage = shorts.indexOfFirst { it.videoId == videoId }.coerceAtLeast(0),
        muted = muted, onMuted = { muted = !muted }, likes = likes, onBack = onClose, onShown = onShown,
        comments = services?.let { s -> { id, dismiss -> VideoCommentsSheet(s, id, dismiss) } },
    )
}

/** The longest a Short can be; a `/shorts/` address of anything longer is an ordinary video. */
private const val SHORT_MAX_SECONDS = 180

private fun following(shorts: List<VideoItem>, others: List<VideoItem>) = (shorts + others).distinctBy { it.videoId }

/** The Short a link names, or null when it is not a Short after all. */
internal fun linkedShort(video: VideoDetails): ShortsList.Linked? {
    if (video.lengthSeconds !in 1..SHORT_MAX_SECONDS || video.liveNow || video.isUpcoming) return null
    return ShortsList.Linked(
        VideoItem(
            type = "shortVideo", videoId = video.videoId, title = video.title, author = video.author, authorId = video.authorId,
            authorThumbnails = video.authorThumbnails, videoThumbnails = video.videoThumbnails, lengthSeconds = video.lengthSeconds,
            viewCount = video.viewCount, published = video.published, publishedText = video.publishedText,
        ),
    )
}
