package it.micheledg.materialious.watch

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import it.micheledg.materialious.data.Comment
import it.micheledg.materialious.data.CommentSort
import it.micheledg.materialious.data.DataServices
import it.micheledg.materialious.data.Thumbs
import it.micheledg.materialious.data.VideoDetails
import it.micheledg.materialious.data.VideoItem
import it.micheledg.materialious.data.VideoRef
import it.micheledg.materialious.ui.Avatar
import it.micheledg.materialious.ui.Loading
import it.micheledg.materialious.ui.Problem
import it.micheledg.materialious.ui.R as UiR
import it.micheledg.materialious.ui.VideoActions
import it.micheledg.materialious.ui.VideoCardModel
import it.micheledg.materialious.ui.VideoListItem
import it.micheledg.materialious.ui.compactCount
import it.micheledg.materialious.ui.problemOf
import it.micheledg.materialious.ui.shareVideo

/**
 * What sits under the player in portrait: title, channel and subscribe, likes, the description, the comments and
 * the related videos. [onLoaded] receives the video's reference once it is known (the history records progress
 * against it).
 */
@Composable
fun WatchRoute(
    services: DataServices,
    videoId: String,
    actions: VideoActions,
    modifier: Modifier = Modifier,
    onLoaded: (VideoRef) -> Unit = {},
    /** Called with a position in milliseconds when a time in the description or a comment is tapped. */
    onSeek: ((Long) -> Unit)? = null,
    viewModel: WatchViewModel = viewModel(key = "watch:$videoId", factory = WatchViewModel.factory(services, videoId)),
) {
    viewModel.onLoaded = onLoaded
    val state by viewModel.state.collectAsStateWithLifecycle()
    val sort by viewModel.commentSort.collectAsStateWithLifecycle()
    val info by viewModel.commentsInfo.collectAsStateWithLifecycle()
    WatchContent(
        state = state, related = viewModel.related.collectAsLazyPagingItems(), comments = viewModel.comments.collectAsLazyPagingItems(),
        commentSort = sort, commentCount = info.count, instance = services.instance, actions = actions,
        onSubscribe = viewModel::toggleSubscribe, onRetry = viewModel::load, onCommentSort = viewModel::setCommentSort,
        modifier = modifier, onSeek = onSeek,
    )
}

@Composable
fun WatchContent(
    state: WatchState,
    related: LazyPagingItems<VideoItem>,
    comments: LazyPagingItems<Comment>,
    commentSort: CommentSort,
    commentCount: Long?,
    instance: String,
    actions: VideoActions,
    onSubscribe: () -> Unit,
    onRetry: () -> Unit,
    onCommentSort: (CommentSort) -> Unit,
    modifier: Modifier = Modifier,
    commentsOpen: Boolean = false,
    onSeek: ((Long) -> Unit)? = null,
) {
    when (state) {
        WatchState.Loading -> Loading(modifier)
        is WatchState.Failed -> Problem(problemOf(state.error), onRetry, modifier)
        is WatchState.Loaded -> {
            var sheet by rememberSaveable { mutableStateOf(commentsOpen) }
            Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
                    item { Title(state.details) }
                    item { ChannelRow(state, instance, onOpen = { actions.onOpenChannel(state.details.authorId) }, onSubscribe = onSubscribe) }
                    item { ActionRow(state.details, instance, actions) }
                    item { Description(state.details.description, onSeek) }
                    item { CommentsTeaser(commentCount, comments, onClick = { sheet = true }) }
                    relatedItems(related, instance, actions)
                }
            }
            if (sheet) CommentsSheet(comments, commentSort, commentCount, onCommentSort, onSeek, onDismiss = { sheet = false })
        }
    }
}

@Composable
private fun Title(d: VideoDetails) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(it.micheledg.materialious.ui.rememberBranding(d.videoId)?.title ?: d.title, style = MaterialTheme.typography.titleLarge)
        val views = d.viewCount.takeIf { it > 0 }?.let { stringResource(UiR.string.views_count, compactCount(it)) }
        val date = VideoCardModel.publishedLabel(d.publishedText, d.published, System.currentTimeMillis()).takeIf { it.isNotBlank() }
        val meta = listOfNotNull(views, date).joinToString(" · ")
        if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ChannelRow(state: WatchState.Loaded, instance: String, onOpen: () -> Unit, onSubscribe: () -> Unit) {
    val d = state.details
    // At large text the button takes its own line: beside the name it would leave a sliver for the words.
    val stacked = LocalDensity.current.fontScale >= 1.5f
    val button: (@Composable () -> Unit)? = state.subscribed?.let { subscribed ->
        {
            if (subscribed) FilledTonalButton(onClick = onSubscribe, enabled = !state.busy) { Text(stringResource(R.string.subscribed), maxLines = 1) }
            else Button(onClick = onSubscribe, enabled = !state.busy) { Text(stringResource(R.string.subscribe), maxLines = 1) }
        }
    }
    val channel: @Composable (Modifier) -> Unit = { modifier ->
        Row(modifier.clickable(onClick = onOpen), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(Thumbs.avatar(d.authorThumbnails, instance), 40.dp)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(d.author, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (d.authorVerified) Icon(Icons.Filled.Verified, contentDescription = stringResource(R.string.verified), modifier = Modifier.padding(start = 4.dp))
                }
                if (d.subCountText.isNotBlank()) Text(d.subCountText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    if (stacked) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            channel(Modifier.fillMaxWidth())
            button?.invoke()
        }
    } else {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            channel(Modifier.weight(1f))
            button?.invoke()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActionRow(d: VideoDetails, instance: String, actions: VideoActions) {
    val context = LocalContext.current
    val ref = VideoRef(d.videoId, d.title, d.author, d.authorId, Thumbs.best(d.videoThumbnails, instance).orEmpty(), d.lengthSeconds, d.viewCount)
    FlowRow(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.Center, itemVerticalAlignment = Alignment.CenterVertically) {
        if (d.likeCount > 0) run {
            Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Filled.ThumbUp, contentDescription = null)
                Text(stringResource(R.string.likes_count, compactCount(d.likeCount)), style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
        }
        run {
            TextButton(onClick = { (actions.onShare ?: { shareVideo(context, it) })(ref) }) {
                Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                Text(stringResource(UiR.string.share), maxLines = 1)
            }
        }
        actions.onAddToPlaylist?.let { add ->
            run {
                TextButton(onClick = { add(ref) }) {
                    Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                    Text(stringResource(R.string.save), maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun Description(text: String, onSeek: ((Long) -> Unit)?) {
    if (text.isBlank()) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(
            rememberTimestampText(text, onSeek), style = MaterialTheme.typography.bodyMedium,
            maxLines = if (expanded) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.clickable { expanded = !expanded },
        )
        TextButton(onClick = { expanded = !expanded }) { Text(stringResource(if (expanded) R.string.show_less else R.string.show_more)) }
    }
}

@Composable
private fun CommentsTeaser(count: Long?, comments: LazyPagingItems<Comment>, onClick: () -> Unit) {
    val first = if (comments.itemCount > 0) comments.peek(0) else null
    HorizontalDivider()
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        headlineContent = {
            Text(if (count != null && count > 0) stringResource(R.string.comments_title_count, compactCount(count)) else stringResource(R.string.comments_title))
        },
        supportingContent = first?.let { c -> { Text(c.content, maxLines = 2, overflow = TextOverflow.Ellipsis) } },
        leadingContent = first?.let { c -> { Avatar(c.authorThumbnail.takeIf { it.isNotBlank() }, 32.dp) } },
    )
    HorizontalDivider()
}

private fun LazyListScope.relatedItems(related: LazyPagingItems<VideoItem>, instance: String, actions: VideoActions) {
    if (related.itemCount > 0) item {
        Text(stringResource(R.string.related_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 4.dp))
    }
    items(count = related.itemCount) { i ->
        related[i]?.let { VideoListItem(VideoCardModel.from(it, instance), actions) }
    }
    when (val append = related.loadState.append) {
        is LoadState.Loading -> item { Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
        is LoadState.Error -> item { Problem(problemOf(append.error), onRetry = { related.retry() }) }
        else -> Unit
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CommentsSheet(comments: LazyPagingItems<Comment>, sort: CommentSort, count: Long?, onSort: (CommentSort) -> Unit, onSeek: ((Long) -> Unit)?, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            if (count != null && count > 0) stringResource(R.string.comments_title_count, compactCount(count)) else stringResource(R.string.comments_title),
            style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = sort == CommentSort.Top, onClick = { onSort(CommentSort.Top) }, label = { Text(stringResource(R.string.sort_top)) })
            FilterChip(selected = sort == CommentSort.New, onClick = { onSort(CommentSort.New) }, label = { Text(stringResource(R.string.sort_new)) })
        }
        CommentList(comments, onSeek = onSeek?.let { seek -> { ms -> seek(ms); onDismiss() } })
    }
}

@Composable
fun CommentList(comments: LazyPagingItems<Comment>, modifier: Modifier = Modifier, onSeek: ((Long) -> Unit)? = null) {
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(bottom = 24.dp)) {
        items(count = comments.itemCount) { i -> comments[i]?.let { CommentRow(it, onSeek) } }
        val refresh = comments.loadState.refresh
        when {
            refresh is LoadState.Loading && comments.itemCount == 0 -> item { Loading(Modifier.fillMaxWidth().padding(32.dp)) }
            refresh is LoadState.Error && comments.itemCount == 0 -> item { Problem(problemOf(refresh.error), onRetry = { comments.retry() }) }
            refresh is LoadState.NotLoading && comments.itemCount == 0 -> item {
                Text(stringResource(R.string.comments_empty), modifier = Modifier.fillMaxWidth().padding(32.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> when (val append = comments.loadState.append) {
                is LoadState.Loading -> item { Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
                is LoadState.Error -> item { Problem(problemOf(append.error), onRetry = { comments.retry() }) }
                else -> Unit
            }
        }
    }
}

@Composable
private fun CommentRow(c: Comment, onSeek: ((Long) -> Unit)?) {
    ListItem(
        leadingContent = { Avatar(c.authorThumbnail.takeIf { it.isNotBlank() }, 40.dp) },
        overlineContent = {
            val parts = listOfNotNull(
                if (c.isPinned) stringResource(R.string.pinned) else null,
                c.author,
                c.publishedText.takeIf { it.isNotBlank() },
                if (c.isEdited) stringResource(R.string.edited) else null,
            )
            Text(parts.joinToString(" · "), maxLines = 2, overflow = TextOverflow.Ellipsis)
        },
        headlineContent = { Text(rememberTimestampText(c.content, onSeek), style = MaterialTheme.typography.bodyMedium) },
        supportingContent = {
            val parts = listOfNotNull(
                c.likeCount.takeIf { it > 0 }?.let { compactCount(it) },
                c.replies?.replyCount?.takeIf { it > 0 }?.let { stringResource(R.string.replies_count, it) },
            )
            if (parts.isNotEmpty()) Text(parts.joinToString(" · "))
        },
    )
}
