package it.micheledg.materialious.watch

import it.micheledg.materialious.ui.OutOfPictureInPicture
import it.micheledg.materialious.ui.notice
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PushPin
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import it.micheledg.materialious.ui.WatchSkeleton
import it.micheledg.materialious.ui.sheetItemColors
import it.micheledg.materialious.ui.stableKeys
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.runtime.remember
import it.micheledg.materialious.player.chapters.Chapters
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.unit.Dp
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
    /** Called with the related videos once the details are in. */
    onRelated: (List<VideoItem>) -> Unit = {},
    /** Called with a position in milliseconds: a chapter, or a time in the description or a comment is tapped. */
    onSeek: ((Long) -> Unit)? = null,
    playsNext: PlaysNext? = null,
    viewModel: WatchViewModel = viewModel(key = "watch:$videoId", factory = WatchViewModel.factory(services, videoId)),
) {
    viewModel.onLoaded = onLoaded
    viewModel.onRelated = onRelated
    LaunchedEffect(viewModel) { viewModel.announce() }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val sort by viewModel.commentSort.collectAsStateWithLifecycle()
    val info by viewModel.commentsInfo.collectAsStateWithLifecycle()
    // Shown here: the app's own messages are under the open player.
    val snackbar = remember { androidx.compose.material3.SnackbarHostState() }
    val saveFailed = stringResource(R.string.subscribe_failed)
    LaunchedEffect(viewModel, saveFailed) { viewModel.failures.collect { snackbar.notice(saveFailed) } }
    Box(modifier) {
        WatchContent(
            state = state, related = viewModel.related.collectAsLazyPagingItems(), comments = viewModel.comments.collectAsLazyPagingItems(),
            commentSort = sort, commentCount = info.count, instance = services.instance, actions = actions,
            onSubscribe = viewModel::toggleSubscribe, onRetry = viewModel::load, onCommentSort = viewModel::setCommentSort,
            repliesOf = viewModel::repliesOf, onSeek = onSeek, playsNext = playsNext,
            modifier = Modifier.fillMaxSize(),
        )
        it.micheledg.materialious.ui.NoticeHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}

/** The video that plays after this one, when a playlist or the queue says which: its title, where it comes from, and what opens the queue. */
data class PlaysNext(val title: String, val source: String, val onOpenQueue: () -> Unit)

@Composable
private fun PlaysNextRow(next: PlaysNext) {
    ListItem(
        modifier = Modifier.clickable(onClick = next.onOpenQueue),
        overlineContent = { Text(stringResource(R.string.related_title)) },
        headlineContent = { Text(next.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(next.source, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingContent = { Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null) },
        trailingContent = { Icon(Icons.Filled.KeyboardArrowUp, contentDescription = null) },
    )
    HorizontalDivider()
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
    descriptionOpen: Boolean = false,
    /** Two columns only: the side column opens on Comments instead of Up next. */
    commentsTab: Boolean = false,
    repliesOf: (Comment) -> kotlinx.coroutines.flow.Flow<androidx.paging.PagingData<Comment>> = { kotlinx.coroutines.flow.emptyFlow() },
    onSeek: ((Long) -> Unit)? = null,
    /** Null while nothing is queued: what plays on is then the first suggestion. */
    playsNext: PlaysNext? = null,
) {
    when (state) {
        WatchState.Loading -> WatchSkeleton(modifier)
        is WatchState.Failed -> Problem(problemOf(state.error), onRetry, modifier)
        is WatchState.Loaded -> {
            var sheet by rememberSaveable { mutableStateOf(commentsOpen) }
            var description by rememberSaveable { mutableStateOf(descriptionOpen) }
            val chapters = remember(state.details.description, state.details.lengthSeconds) {
                Chapters.fromDescription(state.details.description, state.details.lengthSeconds * 1000L)
            }
            val pane = it.micheledg.materialious.player.ui.LocalWatchPane.current
            // With two columns the comments live in the side column, a tab next to the related videos; one column keeps the teaser.
            val details: LazyListScope.() -> Unit = {
                item { Title(state.details, onClick = { description = true }) }
                item { ChannelRow(state, instance, onOpen = { actions.onOpenChannel(state.details.authorId) }, onSubscribe = onSubscribe) }
                item { ActionRow(state.details, instance, actions) }
                if (!chapters.isEmpty) item { ChaptersTeaser(chapters, onClick = { description = true }) }
                if (pane == null) item { CommentsTeaser(commentCount, comments, onClick = { sheet = true }) }
            }
            val relatedKeys = related.stableKeys { it.videoId }
            if (pane == null) {
                Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
                        details()
                        relatedItems(related, relatedKeys, instance, actions, playsNext)
                    }
                }
            } else {
                val bars = WindowInsets.statusBars.asPaddingValues()
                val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                val sideColumn: @Composable (Modifier, Dp) -> Unit = { m, top ->
                    SideColumn(related, comments, commentSort, commentCount, onCommentSort, repliesOf, onSeek, instance, actions, m, top, bottom, commentsTab, playsNext)
                }
                if (pane.beside) {
                    // A wide window, as on a tablet on its side: the video and its details on the left, the related videos and the
                    // comments in a column of their own that runs the whole height at the right (the player draws the video over the
                    // corner the left column leaves free).
                    Row(modifier.fillMaxSize()) {
                        Column(Modifier.weight(1f).fillMaxHeight()) {
                            Spacer(Modifier.height(pane.videoHeight))
                            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp + bottom)) { details() }
                        }
                        sideColumn(Modifier.width(pane.side).fillMaxHeight(), bars.calculateTopPadding())
                    }
                } else {
                    // A tablet in portrait: the video spans the width, and under it the details sit next to the same side column.
                    Row(modifier.fillMaxSize()) {
                        LazyColumn(Modifier.weight(1f).fillMaxHeight(), contentPadding = PaddingValues(bottom = 16.dp + bottom)) { details() }
                        VerticalDivider()
                        sideColumn(Modifier.width(pane.side).fillMaxHeight(), 0.dp)
                    }
                }
            }
            if (sheet) CommentsSheet(comments, commentSort, commentCount, onCommentSort, repliesOf, onSeek, onDismiss = { sheet = false })
            if (description) DescriptionSheet(state.details, chapters, onSeek = onSeek?.let { seek -> { ms -> description = false; seek(ms) } }, onDismiss = { description = false })
        }
    }
}

@Composable
private fun Title(d: VideoDetails, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(it.micheledg.materialious.ui.rememberBranding(d.videoId)?.title ?: d.title, style = MaterialTheme.typography.titleLarge)
        val views = d.viewCount.takeIf { it > 0 }?.let { stringResource(UiR.string.views_count, compactCount(it)) }
        val date = VideoCardModel.publishedLabel(d.publishedText, d.published, System.currentTimeMillis()).takeIf { it.isNotBlank() }
        val meta = listOfNotNull(views, date).joinToString(" · ")
        // The tail "…more" says the block opens the description, as in YouTube.
        Text(
            if (meta.isNotEmpty()) "$meta  ${stringResource(R.string.more_ellipsis)}" else stringResource(R.string.more_ellipsis),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ChannelRow(state: WatchState.Loaded, instance: String, onOpen: () -> Unit, onSubscribe: () -> Unit) {
    val d = state.details
    // At large text the button takes its own line: beside the name it would leave a sliver for the words.
    val stacked = LocalDensity.current.fontScale >= 1.5f
    var confirm by rememberSaveable { mutableStateOf(false) }
    if (confirm) it.micheledg.materialious.ui.UnsubscribeDialog(d.author, onConfirm = { confirm = false; onSubscribe() }, onDismiss = { confirm = false })
    val button: (@Composable () -> Unit)? = state.subscribed?.let { subscribed ->
        {
            if (subscribed) it.micheledg.materialious.ui.SubscribedButton(d.authorId, stringResource(R.string.subscribed), enabled = !state.busy, onUnsubscribe = { confirm = true })
            else Button(onClick = onSubscribe, enabled = !state.busy) { Text(stringResource(R.string.subscribe), maxLines = 1) }
        }
    }
    val channel: @Composable (Modifier) -> Unit = { modifier ->
        Row(modifier.clickable(onClick = onOpen).heightIn(min = 48.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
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

/** Under this the video has only just begun and the plain link is what is meant. */
private const val SHARE_AT_MIN_SECONDS = 10

@Composable
private fun ActionRow(d: VideoDetails, instance: String, actions: VideoActions) {
    val context = LocalContext.current
    val ref = VideoRef(d.videoId, d.title, d.author, d.authorId, Thumbs.best(d.videoThumbnails, instance).orEmpty(), d.lengthSeconds, d.viewCount)
    val position = it.micheledg.materialious.ui.LocalPlaybackPosition.current
    var askShare by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    if (askShare) it.micheledg.materialious.ui.ShareDialog(
        atSeconds = ((position?.positionMs ?: 0) / 1000).toInt(),
        onShare = { at -> askShare = false; shareVideo(context, ref, at) }, onDismiss = { askShare = false },
    )
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        val likes = actions.likes
        if (likes != null) item {
            val liked by likes.liked.collectAsStateWithLifecycle()
            val on = d.videoId in liked
            FilterChip(
                selected = on, onClick = { likes.onToggle(ref) },
                leadingIcon = { Icon(if (on) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) },
                label = { Text(if (d.likeCount > 0) compactCount(d.likeCount) else stringResource(R.string.like), maxLines = 1) },
            )
        } else if (d.likeCount > 0) item {
            AssistChip(
                onClick = {}, enabled = false,
                leadingIcon = { Icon(Icons.Filled.ThumbUp, contentDescription = null, modifier = Modifier.size(AssistChipDefaults.IconSize)) },
                label = { Text(compactCount(d.likeCount), maxLines = 1) },
            )
        }
        item {
            AssistChip(
                onClick = {
                    val at = position?.takeIf { it.videoId == d.videoId }?.let { (it.positionMs / 1000).toInt() } ?: 0
                    if (actions.onShare == null && at >= SHARE_AT_MIN_SECONDS) askShare = true else (actions.onShare ?: { shareVideo(context, it) })(ref)
                },
                leadingIcon = { Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(AssistChipDefaults.IconSize)) },
                label = { Text(stringResource(UiR.string.share), maxLines = 1) },
            )
        }
        actions.onPlayOnTv?.let { play ->
            item {
                AssistChip(
                    onClick = { play(ref) },
                    leadingIcon = { Icon(Icons.Filled.Cast, contentDescription = null, modifier = Modifier.size(AssistChipDefaults.IconSize)) },
                    label = { Text(stringResource(UiR.string.play_on_tv), maxLines = 1) },
                )
            }
        }
        actions.queueing?.let { q ->
            item {
                AssistChip(
                    onClick = { q.add(ref) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null, modifier = Modifier.size(AssistChipDefaults.IconSize)) },
                    label = { Text(stringResource(UiR.string.add_to_queue), maxLines = 1) },
                )
            }
        }
        actions.onAddToPlaylist?.let { add ->
            item {
                AssistChip(
                    onClick = { add(ref) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null, modifier = Modifier.size(AssistChipDefaults.IconSize)) },
                    label = { Text(stringResource(R.string.save), maxLines = 1) },
                )
            }
        }
    }
}

/** The one line that tells a video has chapters; it opens the description, where they are listed. */
@Composable
private fun ChaptersTeaser(chapters: Chapters, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        headlineContent = { Text(stringResource(R.string.chapters_title, chapters.list.size)) },
        supportingContent = { Text(chapters.list.first().title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
    )
}

/** Title, numbers, chapters and the description of the video, in a sheet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DescriptionSheet(d: VideoDetails, chapters: Chapters, onSeek: ((Long) -> Unit)?, onDismiss: () -> Unit) {
    OutOfPictureInPicture {
        ModalBottomSheet(onDismissRequest = onDismiss) {
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                item {
                    Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(it.micheledg.materialious.ui.rememberBranding(d.videoId)?.title ?: d.title, style = MaterialTheme.typography.titleMedium)
                        val parts = listOfNotNull(
                            d.viewCount.takeIf { it > 0 }?.let { stringResource(UiR.string.views_count, compactCount(it)) },
                            d.likeCount.takeIf { it > 0 }?.let { stringResource(R.string.likes_count, compactCount(it)) },
                            VideoCardModel.publishedLabel(d.publishedText, d.published, System.currentTimeMillis()).takeIf { it.isNotBlank() },
                        )
                        if (parts.isNotEmpty()) Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (!chapters.isEmpty) {
                    item { Text(stringResource(R.string.chapters_title, chapters.list.size), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 24.dp, top = 16.dp, end = 24.dp, bottom = 4.dp)) }
                    items(chapters.list, contentType = { "chapter" }) { c ->
                        ListItem(
                            colors = sheetItemColors(),
                            modifier = if (onSeek != null) Modifier.clickable { onSeek(c.startMs) } else Modifier,
                            overlineContent = { Text(clock(c.startMs)) },
                            headlineContent = { Text(c.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        )
                    }
                }
                if (d.description.isNotBlank()) item {
                    Text(rememberTimestampText(d.description, onSeek), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp))
                }
            }
        }
    }
}

private fun clock(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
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

private fun LazyListScope.relatedItems(related: LazyPagingItems<VideoItem>, keys: (Int) -> Any, instance: String, actions: VideoActions, next: PlaysNext?, title: Boolean = true) {
    if (next != null) item(key = "plays-next") { PlaysNextRow(next) }
    if (title && related.itemCount > 0) item {
        Text(stringResource(if (next == null) R.string.related_title else R.string.related_suggestions), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 4.dp))
    }
    items(count = related.itemCount, key = keys, contentType = { "related" }) { i ->
        related[i]?.let { VideoListItem(VideoCardModel.from(it, instance), actions) }
    }
    when (val append = related.loadState.append) {
        is LoadState.Loading -> item { Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
        is LoadState.Error -> item { Problem(problemOf(append.error), onRetry = { related.retry() }) }
        else -> Unit
    }
}

/** The comments column of a wide watch page: Up next and Comments as two tabs, one list under them. */
@Composable
private fun SideColumn(
    related: LazyPagingItems<VideoItem>,
    comments: LazyPagingItems<Comment>,
    sort: CommentSort,
    count: Long?,
    onSort: (CommentSort) -> Unit,
    repliesOf: (Comment) -> kotlinx.coroutines.flow.Flow<androidx.paging.PagingData<Comment>>,
    onSeek: ((Long) -> Unit)?,
    instance: String,
    actions: VideoActions,
    modifier: Modifier,
    top: Dp,
    bottom: Dp,
    commentsFirst: Boolean = false,
    next: PlaysNext? = null,
) {
    var tab by rememberSaveable { mutableIntStateOf(if (commentsFirst) 1 else 0) }
    val relatedKeys = related.stableKeys { it.videoId }
    Column(modifier.padding(top = top)) {
        PrimaryScrollableTabRow(selectedTabIndex = tab, edgePadding = 0.dp) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text(stringResource(R.string.related_title), maxLines = 1) })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text(stringResource(R.string.comments_title), maxLines = 1) })
        }
        if (tab == 0) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp + bottom)) { relatedItems(related, relatedKeys, instance, actions, next, title = false) }
        } else {
            CommentsPanel(comments, sort, count, onSort, repliesOf, onSeek, title = false, fill = true, bottom = bottom)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CommentsSheet(
    comments: LazyPagingItems<Comment>, sort: CommentSort, count: Long?, onSort: (CommentSort) -> Unit,
    repliesOf: (Comment) -> kotlinx.coroutines.flow.Flow<androidx.paging.PagingData<Comment>>, onSeek: ((Long) -> Unit)?, onDismiss: () -> Unit,
) {
    OutOfPictureInPicture {
        ModalBottomSheet(onDismissRequest = onDismiss) {
            // As tall as it can get from the start: a sheet that grows when the comments arrive has no half-way stop, so it would
            // jump over the whole video and take two backs to close.
            CommentsPanel(comments, sort, count, onSort, repliesOf, onSeek?.let { seek -> { ms -> seek(ms); onDismiss() } }, title = true, fill = true)
        }
    }
}

/**
 * The comments of the video: the sort chips and the list, and the replies of one comment in place of them. [title] adds the
 * heading (a sheet has one, a tab is its own heading); [fill] makes the list take the height it is given.
 */
@Composable
fun CommentsPanel(
    comments: LazyPagingItems<Comment>, sort: CommentSort, count: Long?, onSort: (CommentSort) -> Unit,
    repliesOf: (Comment) -> kotlinx.coroutines.flow.Flow<androidx.paging.PagingData<Comment>>, onSeek: ((Long) -> Unit)?,
    title: Boolean, fill: Boolean, bottom: Dp = 0.dp,
) {
    var parent by remember { mutableStateOf<Comment?>(null) }
    // Held above the switch to a comment's replies, so coming back finds the list where it was.
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    Column(if (fill) Modifier.fillMaxSize() else Modifier) {
        val open = parent
        if (open != null) {
            val replies = remember(open.commentId) { repliesOf(open) }.collectAsLazyPagingItems()
            androidx.activity.compose.BackHandler { parent = null }
            Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { parent = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(UiR.string.back)) }
                Text(stringResource(R.string.replies_title), style = MaterialTheme.typography.titleMedium)
            }
            CommentRow(open, onReplies = null, onSeek = onSeek)
            HorizontalDivider()
            CommentList(replies, if (fill) Modifier.weight(1f) else Modifier, onReplies = null, onSeek = onSeek, bottom = bottom)
        } else {
            if (title) Text(
                if (count != null && count > 0) stringResource(R.string.comments_title_count, compactCount(count)) else stringResource(R.string.comments_title),
                style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            Row(Modifier.padding(horizontal = 16.dp, vertical = if (title) 0.dp else 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = sort == CommentSort.Top, onClick = { onSort(CommentSort.Top) }, label = { Text(stringResource(R.string.sort_top)) })
                FilterChip(selected = sort == CommentSort.New, onClick = { onSort(CommentSort.New) }, label = { Text(stringResource(R.string.sort_new)) })
            }
            CommentList(comments, if (fill) Modifier.weight(1f) else Modifier, onReplies = { parent = it }, onSeek = onSeek, bottom = bottom, state = listState)
        }
    }
}

@Composable
fun CommentList(comments: LazyPagingItems<Comment>, modifier: Modifier = Modifier, onReplies: ((Comment) -> Unit)? = null, onSeek: ((Long) -> Unit)? = null, bottom: Dp = 0.dp, state: androidx.compose.foundation.lazy.LazyListState = androidx.compose.foundation.lazy.rememberLazyListState()) {
    val keys = comments.stableKeys { it.commentId }
    LazyColumn(modifier.fillMaxWidth(), state = state, contentPadding = PaddingValues(bottom = 24.dp + bottom)) {
        items(count = comments.itemCount, key = keys, contentType = { "comment" }) { i -> comments[i]?.let { CommentRow(it, onReplies, onSeek) } }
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
private fun CommentRow(c: Comment, onReplies: ((Comment) -> Unit)?, onSeek: ((Long) -> Unit)? = null) {
    ListItem(
        colors = sheetItemColors(),
        modifier = if (onReplies != null && (c.replies?.replyCount ?: 0) > 0) Modifier.clickable { onReplies(c) } else Modifier,
        leadingContent = { Avatar(c.authorThumbnail.takeIf { it.isNotBlank() }, 40.dp) },
        overlineContent = {
            Column {
                if (c.isPinned) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 2.dp)) {
                    Icon(Icons.Filled.PushPin, contentDescription = null, modifier = Modifier.size(14.dp).padding(end = 4.dp))
                    Text(stringResource(R.string.pinned), style = MaterialTheme.typography.labelSmall)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // The creator's own comments carry the name on a tonal pill, as in the YouTube app.
                    if (c.authorIsChannelOwner) androidx.compose.material3.Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer) {
                        Text(c.author, Modifier.padding(horizontal = 6.dp, vertical = 1.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    } else Text(c.author, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    val rest = listOfNotNull(c.publishedText.takeIf { it.isNotBlank() }, if (c.isEdited) stringResource(R.string.edited) else null)
                    if (rest.isNotEmpty()) Text(" · " + rest.joinToString(" · "), maxLines = 1)
                }
            }
        },
        headlineContent = { Text(rememberTimestampText(c.content, onSeek), style = MaterialTheme.typography.bodyMedium) },
        supportingContent = {
            val replies = c.replies?.replyCount?.takeIf { it > 0 }
            if (c.likeCount > 0 || c.creatorHeart != null || replies != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (c.likeCount > 0) Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.ThumbUp, contentDescription = null, modifier = Modifier.size(16.dp).padding(end = 4.dp))
                    Text(compactCount(c.likeCount))
                }
                c.creatorHeart?.let { heart ->
                    val says = stringResource(R.string.creator_hearted, heart.creatorName)
                    Box(Modifier.semantics { contentDescription = says }) {
                        Avatar(heart.creatorThumbnail.takeIf { it.isNotBlank() }, 20.dp)
                        Icon(Icons.Filled.Favorite, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.align(Alignment.BottomEnd).size(10.dp))
                    }
                }
                if (replies != null) Text(androidx.compose.ui.res.pluralStringResource(R.plurals.replies_count, replies, replies))
            }
        },
    )
}
