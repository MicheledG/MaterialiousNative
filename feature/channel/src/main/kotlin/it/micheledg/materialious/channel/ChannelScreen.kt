package it.micheledg.materialious.channel

import it.micheledg.materialious.ui.rememberGridMode
import it.micheledg.materialious.ui.ShortsSkeleton
import it.micheledg.materialious.ui.ShortsGrid
import it.micheledg.materialious.ui.ShortCard
import it.micheledg.materialious.ui.RowsSkeleton
import it.micheledg.materialious.ui.CardsSkeleton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import it.micheledg.materialious.data.ChannelDetails
import it.micheledg.materialious.data.ChannelSort
import it.micheledg.materialious.data.ChannelTab
import it.micheledg.materialious.data.DataServices
import it.micheledg.materialious.data.PlaylistItem
import it.micheledg.materialious.data.Thumbs
import it.micheledg.materialious.data.VideoItem
import it.micheledg.materialious.ui.Avatar
import it.micheledg.materialious.ui.ChannelSkeleton
import it.micheledg.materialious.ui.PagedGrid
import it.micheledg.materialious.ui.PlaylistListItem
import it.micheledg.materialious.ui.PlaylistRowModel
import it.micheledg.materialious.ui.Problem
import it.micheledg.materialious.ui.R as UiR
import it.micheledg.materialious.ui.Thumbnail
import it.micheledg.materialious.ui.VideoActions
import it.micheledg.materialious.ui.VideoCard
import it.micheledg.materialious.ui.VideoCardModel
import it.micheledg.materialious.ui.VideoListItem
import it.micheledg.materialious.ui.compactCount
import it.micheledg.materialious.ui.problemOf
import java.text.DateFormat
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.ButtonDefaults
import androidx.compose.ui.platform.testTag
import java.util.Date

class ChannelActions(
    val video: VideoActions,
    val onOpenPlaylist: (playlistId: String) -> Unit,
    /** A Short of the Shorts tab was picked: [shorts] is that tab's list, in the order of the sort chip. */
    val onOpenShort: ((shorts: kotlinx.coroutines.flow.Flow<androidx.paging.PagingData<VideoItem>>, videoId: String) -> Unit)? = null,
    /** Plays the channel's uploads in the order of the sort chip, or (true) shuffled; null hides the buttons. */
    val onPlayUploads: ((channelId: String, sort: ChannelSort, shuffle: Boolean) -> Unit)? = null,
    /** The page opened from what was saved, the network being down: the host tells the viewer. */
    val onOffline: () -> Unit = {},
    /** The channel's name, once read, for the host's app bar. */
    val onTitle: (String) -> Unit = {},
    /** The server did not take the subscribe or unsubscribe: the host tells the viewer. */
    val onFailed: () -> Unit = {},
)

/** The channel page of [channelId]: banner, identity, subscribe, tabs and the paged lists. */
@Composable
fun ChannelRoute(
    services: DataServices,
    channelId: String,
    actions: ChannelActions,
    modifier: Modifier = Modifier,
    viewModel: ChannelViewModel = viewModel(key = "channel:$channelId", factory = ChannelViewModel.factory(services, channelId)),
) {
    val header = viewModel.header.collectAsStateWithLifecycle().value
    val tab = viewModel.tab.collectAsStateWithLifecycle().value
    val sort = viewModel.sort.collectAsStateWithLifecycle().value
    val offline = viewModel.offline.collectAsStateWithLifecycle().value
    androidx.compose.runtime.LaunchedEffect(offline) { if (offline) actions.onOffline() }
    val name = (header as? ChannelHeader.Loaded)?.details?.author
    androidx.compose.runtime.LaunchedEffect(name) { name?.let(actions.onTitle) }
    val onFailed by androidx.compose.runtime.rememberUpdatedState(actions.onFailed)
    androidx.compose.runtime.LaunchedEffect(viewModel) { viewModel.failures.collect { onFailed() } }
    val shortActions = actions.onOpenShort?.let { open -> actions.video.withOpen { id -> open(viewModel.videos, id) } } ?: actions.video
    ChannelContent(
        header = header, tab = tab, sort = sort,
        videos = viewModel.videos.collectAsLazyPagingItems(), playlists = viewModel.playlists.collectAsLazyPagingItems(),
        instance = services.instance, actions = actions,
        onTab = viewModel::selectTab, onSort = viewModel::setSort, onToggleSubscribe = viewModel::toggleSubscribe, onRetry = viewModel::load,
        modifier = modifier, shortActions = shortActions,
    )
}

@Composable
fun ChannelContent(
    header: ChannelHeader,
    tab: ChannelTab,
    sort: ChannelSort,
    videos: LazyPagingItems<VideoItem>,
    playlists: LazyPagingItems<PlaylistItem>,
    instance: String,
    actions: ChannelActions,
    onTab: (ChannelTab) -> Unit,
    onSort: (ChannelSort) -> Unit,
    onToggleSubscribe: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    /** What the Shorts tab does with a Short: the host's viewer, or the watch page. */
    shortActions: VideoActions = actions.video,
) {
    when (header) {
        ChannelHeader.Loading -> ChannelSkeleton(modifier)
        is ChannelHeader.Failed -> Problem(problemOf(header.error), onRetry, modifier)
        is ChannelHeader.Loaded -> {
            val top: @Composable () -> Unit = { ChannelTop(header, tab, instance, onTab, onToggleSubscribe) }
            when (tab) {
                ChannelTab.About -> LazyColumn(modifier.fillMaxSize()) {
                    item { top() }
                    item { About(header.details) }
                }
                ChannelTab.Playlists -> PagedGrid(
                    items = playlists, modifier = modifier, fullSpan = { true }, id = { it.playlistId },
                    header = { item(span = { GridItemSpan(maxLineSpan) }) { top() } },
                ) { p, _ -> PlaylistListItem(PlaylistRowModel.from(p, instance), onClick = { actions.onOpenPlaylist(p.playlistId) }) }
                else -> PagedGrid(
                    items = videos, modifier = modifier, id = { it.videoId },
                    mode = if (tab == ChannelTab.Shorts) ShortsGrid else rememberGridMode(),
                    skeleton = { if (tab == ChannelTab.Shorts) ShortsSkeleton() else if (it.rows) RowsSkeleton() else CardsSkeleton(edgeToEdge = it.edgeToEdge) },
                    header = {
                        item(span = { GridItemSpan(maxLineSpan) }) { top() }
                        val play = actions.onPlayUploads
                        if (tab == ChannelTab.Videos && play != null) item(span = { GridItemSpan(maxLineSpan) }) { PlayRow { shuffle -> play(header.details.authorId, sort, shuffle) } }
                        item(span = { GridItemSpan(maxLineSpan) }) { SortRow(sort, onSort) }
                    },
                ) { v, mode ->
                    val model = VideoCardModel.from(v, instance)
                    if (tab == ChannelTab.Shorts) ShortCard(model, shortActions)
                    else if (mode.rows) VideoListItem(model, actions.video) else VideoCard(model, actions.video, edgeToEdge = mode.edgeToEdge)
                }
            }
        }
    }
}

@Composable
private fun ChannelTop(header: ChannelHeader.Loaded, tab: ChannelTab, instance: String, onTab: (ChannelTab) -> Unit, onToggleSubscribe: () -> Unit) {
    val d = header.details
    Column(Modifier.fillMaxWidth()) {
        Thumbnail(Thumbs.banner(d.authorBanners, instance), Modifier.fillMaxWidth().aspectRatio(16f / 4f))
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(Thumbs.avatar(d.authorThumbnails, instance), 72.dp)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(d.author, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (d.authorVerified) Icon(Icons.Filled.Verified, contentDescription = stringResource(R.string.verified), modifier = Modifier.padding(start = 4.dp))
                }
                if (d.subCount > 0) Text(stringResource(UiR.string.subscribers_count, compactCount(d.subCount)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        val context = androidx.compose.ui.platform.LocalContext.current
        var confirm by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
        if (confirm) it.micheledg.materialious.ui.UnsubscribeDialog(d.author, onConfirm = { confirm = false; onToggleSubscribe() }, onDismiss = { confirm = false })
        Row(Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            header.subscribed?.let { subscribed ->
                if (subscribed) it.micheledg.materialious.ui.SubscribedButton(d.authorId, stringResource(R.string.subscribed), enabled = !header.busy, onUnsubscribe = { confirm = true })
                else Button(onClick = onToggleSubscribe, enabled = !header.busy) { Text(stringResource(R.string.subscribe)) }
            }
            androidx.compose.material3.TextButton(onClick = { it.micheledg.materialious.ui.shareChannel(context, d.authorId, d.author) }) {
                Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                Text(stringResource(UiR.string.share), maxLines = 1)
            }
        }
        val tabs = tabsOf(d)
        PrimaryScrollableTabRow(selectedTabIndex = tabs.indexOf(tab).coerceAtLeast(0), edgePadding = 8.dp) {
            tabs.forEach { t -> Tab(selected = t == tab, onClick = { onTab(t) }, text = { Text(stringResource(tabLabel(t)), maxLines = 1) }) }
        }
    }
}

@Composable
private fun PlayRow(onPlay: (shuffle: Boolean) -> Unit) {
    Row(Modifier.padding(horizontal = 16.dp).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { onPlay(false) }, modifier = Modifier.testTag("channel-play")) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(stringResource(R.string.play_all), maxLines = 1)
        }
        androidx.compose.material3.FilledTonalButton(onClick = { onPlay(true) }, modifier = Modifier.testTag("channel-shuffle")) {
            Icon(Icons.Filled.Shuffle, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(stringResource(R.string.shuffle), maxLines = 1)
        }
    }
}

@Composable
private fun SortRow(sort: ChannelSort, onSort: (ChannelSort) -> Unit) {
    LazyRow(contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        items(ChannelSort.entries.size, key = { it }) { i ->
            val s = ChannelSort.entries[i]
            FilterChip(selected = s == sort, onClick = { onSort(s) }, label = { Text(stringResource(sortLabel(s))) })
        }
    }
}

@Composable
private fun About(d: ChannelDetails) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val facts = listOfNotNull(
            d.subCount.takeIf { it > 0 }?.let { stringResource(UiR.string.subscribers_count, compactCount(it)) },
            d.totalViews.takeIf { it > 0 }?.let { stringResource(R.string.stat_total_views, compactCount(it)) },
            d.joined.takeIf { it > 0 }?.let { stringResource(R.string.stat_joined, DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(it * 1000))) },
        )
        facts.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (d.description.isNotBlank()) Text(d.description, style = MaterialTheme.typography.bodyLarge)
    }
}

private fun tabLabel(t: ChannelTab) = when (t) {
    ChannelTab.Videos -> R.string.tab_videos
    ChannelTab.Shorts -> R.string.tab_shorts
    ChannelTab.Live -> R.string.tab_live
    ChannelTab.Playlists -> R.string.tab_playlists
    ChannelTab.About -> R.string.tab_about
}

private fun sortLabel(s: ChannelSort) = when (s) {
    ChannelSort.Newest -> R.string.sort_newest
    ChannelSort.Popular -> R.string.sort_popular
    ChannelSort.Oldest -> R.string.sort_oldest
}
