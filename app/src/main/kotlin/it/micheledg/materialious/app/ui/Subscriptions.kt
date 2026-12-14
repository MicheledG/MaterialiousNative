package it.micheledg.materialious.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import it.micheledg.materialious.R
import it.micheledg.materialious.app.data.ChannelsController
import it.micheledg.materialious.app.data.ChannelsState
import it.micheledg.materialious.app.data.FeedState
import it.micheledg.materialious.data.DataServices
import it.micheledg.materialious.data.Subscription
import it.micheledg.materialious.data.Thumbs
import it.micheledg.materialious.network.FeedVideo
import it.micheledg.materialious.network.SyncedSettings
import it.micheledg.materialious.ui.ChannelAvatar
import it.micheledg.materialious.ui.Placeholder
import it.micheledg.materialious.ui.VideoCardModel

/** The order of the channels list. */
enum class ChannelOrder(val label: Int) {
    Name(R.string.channels_sort_name),
    Recent(R.string.channels_sort_recent),
}

/** The channels by name, ignoring case. */
fun sortChannels(channels: List<Subscription>): List<Subscription> =
    channels.sortedWith(compareBy<Subscription> { it.author.lowercase() }.thenBy { it.authorId })

/** Channels most recently heard from first, by the loaded feed; the rest follow by name. */
fun orderChannels(channels: List<Subscription>, videos: List<FeedVideo>): List<Subscription> {
    val latest = HashMap<String, Long>()
    videos.forEach { v -> if (v.published > (latest[v.authorId] ?: -1L)) latest[v.authorId] = v.published }
    return channels.sortedWith(compareByDescending<Subscription> { latest[it.authorId] ?: -1L }.thenBy { it.author.lowercase() })
}

/** The channels whose name holds [query], in the given order; a blank query keeps all. */
fun filterChannels(channels: List<Subscription>, query: String): List<Subscription> {
    val q = query.trim()
    return if (q.isEmpty()) channels else channels.filter { it.author.contains(q, ignoreCase = true) }
}

/** The two halves of the Subscriptions tab. */
enum class SubscriptionsMode(val label: Int) {
    Channels(R.string.subscriptions_channels),
    Videos(R.string.subscriptions_videos),
}

/** The Subscriptions tab, wired to the profile: the channels it follows, and the plain feed of their videos. */
@Composable
fun SubscriptionsTab(
    services: DataServices,
    settings: SyncedSettings,
    serverUrl: String,
    feed: FeedState,
    actions: ShellActions,
    grid: LazyGridState = rememberLazyGridState(),
) {
    val scope = rememberCoroutineScope()
    val controller = remember(services) {
        ChannelsController(scope, services.subscriptions::list, services.subscriptions::subscribe, services.subscriptions::unsubscribe)
    }
    LaunchedEffect(controller) { controller.refresh() }
    val state by controller.state.collectAsState()
    val unsubscribedFrom = stringResource(R.string.channel_unsubscribed)
    val undo = stringResource(R.string.undo)
    SubscriptionsScreen(
        state, settings, serverUrl, feed, actions, grid,
        onRefreshChannels = controller::refresh,
        onUnsubscribe = { ch ->
            controller.remove(ch)
            actions.onUndoable(String.format(unsubscribedFrom, ch.author), undo) { controller.restore(ch) }
        },
    )
}

/** The Subscriptions tab with its state given: a switch between the channels and their videos. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubscriptionsScreen(
    state: ChannelsState,
    settings: SyncedSettings,
    serverUrl: String,
    feed: FeedState,
    actions: ShellActions,
    grid: LazyGridState = rememberLazyGridState(),
    onRefreshChannels: () -> Unit = {},
    onUnsubscribe: (Subscription) -> Unit = {},
    initialMode: SubscriptionsMode = SubscriptionsMode.Channels,
    initialQuery: String = "",
) {
    var mode by rememberSaveable { mutableStateOf(initialMode) }
    Column(Modifier.fillMaxSize()) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            SubscriptionsMode.entries.forEachIndexed { i, m ->
                SegmentedButton(
                    selected = mode == m,
                    onClick = { mode = m },
                    shape = SegmentedButtonDefaults.itemShape(i, SubscriptionsMode.entries.size),
                    modifier = Modifier.testTag("mode-${m.name}"),
                ) { Text(stringResource(m.label), maxLines = 1) }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (mode) {
                SubscriptionsMode.Channels -> ChannelsPane(state, settings, serverUrl, feed.videos, actions, onRefreshChannels, onUnsubscribe, initialQuery)
                SubscriptionsMode.Videos -> SubscriptionsVideos(settings, serverUrl, feed, actions, grid)
            }
        }
    }
}

/** What Home was before it was diversified: the videos of the channels followed, newest first, whoever uploads most. */
@Composable
private fun SubscriptionsVideos(settings: SyncedSettings, serverUrl: String, feed: FeedState, actions: ShellActions, grid: LazyGridState) {
    val instance = settings.feedInstance ?: serverUrl
    var filter by rememberSaveable { mutableStateOf(FeedFilter.All) }
    val now = System.currentTimeMillis() / 1000
    val shown = if (filter == FeedFilter.All) feed.videos else feed.videos.filter { filter.accepts(it, now) }
    val cards = shown.map { VideoCardModel.from(it.toItem(settings.displayThumbnailAvatars), instance) }
    val chips = FeedFilter.entries.filter { !settings.hideShorts || it != FeedFilter.Shorts }
    FeedContent(
        feed, cards, actions.onRefresh,
        { if (filter == FeedFilter.All || feed.videos.size < 150) actions.onLoadMore() },
        actions.video, grid = grid, filter = filter,
        filters = if (feed.videos.isEmpty()) emptyList() else chips, onFilter = { filter = it },
    )
}

/** The channels followed: search, sort, an entry to add one, and a row each with its Subscribed button. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChannelsPane(
    state: ChannelsState,
    settings: SyncedSettings,
    serverUrl: String,
    videos: List<FeedVideo>,
    actions: ShellActions,
    onRefresh: () -> Unit,
    onUnsubscribe: (Subscription) -> Unit,
    initialQuery: String,
    list: LazyListState = rememberLazyListState(),
) {
    val instance = settings.feedInstance ?: serverUrl
    var query by rememberSaveable { mutableStateOf(initialQuery) }
    var order by rememberSaveable { mutableStateOf(ChannelOrder.Name) }
    val avatars = remember(videos, instance) {
        videos.associate { v -> v.authorId to Thumbs.avatar(v.toItem(true).authorThumbnails, instance) }
    }
    val channels = state.channels
    val shown = remember(channels, videos, order, query) {
        val ordered = when (order) {
            ChannelOrder.Name -> sortChannels(channels.orEmpty())
            ChannelOrder.Recent -> orderChannels(channels.orEmpty(), videos)
        }
        filterChannels(ordered, query)
    }
    PullToRefreshBox(isRefreshing = state.refreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state = list) {
            item(key = "search") {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = query, onValueChange = { query = it }, singleLine = true,
                        modifier = Modifier.weight(1f).testTag("channels-search"),
                        placeholder = { Text(stringResource(R.string.channels_search), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        trailingIcon = if (query.isEmpty()) null else ({
                            IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.channels_search_clear)) }
                        }),
                        shape = MaterialTheme.shapes.extraLarge,
                    )
                    SortMenu(order) { order = it }
                }
            }
            item(key = "add") {
                ListItem(
                    modifier = Modifier.clickable(onClick = actions.onAddChannel).testTag("channels-add"),
                    leadingContent = { Icon(Icons.Filled.Add, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    headlineContent = { Text(stringResource(R.string.channels_add), color = MaterialTheme.colorScheme.primary) },
                )
            }
            when {
                channels == null -> Unit
                state.failed && channels.isEmpty() -> item(key = "failed") { ChannelsFailed(onRefresh) }
                channels.isEmpty() -> item(key = "empty") { Placeholder(stringResource(R.string.subscriptions_empty), icon = Icons.Filled.Subscriptions) }
                shown.isEmpty() -> item(key = "none") { Placeholder(stringResource(R.string.channels_none_match), icon = Icons.Filled.SearchOff) }
                else -> items(shown, key = { it.authorId }) { ch ->
                    ChannelRow(ch, avatars[ch.authorId], onOpen = { actions.onOpenChannel(ch.authorId) }, onUnsubscribe = { onUnsubscribe(ch) }, menu = { ChannelMenu(ch, actions.home) })
                }
            }
        }
    }
}

@Composable
private fun SortMenu(order: ChannelOrder, onSelect: (ChannelOrder) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.testTag("channels-sort")) {
            Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = stringResource(R.string.channels_sort))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            ChannelOrder.entries.forEach { o ->
                DropdownMenuItem(
                    text = { Text(stringResource(o.label)) },
                    trailingIcon = { if (o == order) Icon(Icons.Filled.Check, contentDescription = null) },
                    onClick = { open = false; onSelect(o) },
                )
            }
        }
    }
}

@Composable
private fun ChannelsFailed(onRetry: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.channels_failed), style = MaterialTheme.typography.bodyLarge)
        Button(onClick = onRetry) { Text(stringResource(R.string.retry)) }
    }
}

/** A channel followed: its picture and name open it, the Subscribed button unsubscribes. */
@Composable
fun ChannelRow(channel: Subscription, avatar: String?, onOpen: () -> Unit, onUnsubscribe: () -> Unit, modifier: Modifier = Modifier, menu: (@Composable () -> Unit)? = null) {
    // With very large text the button would squeeze the name into broken words: it goes under the name instead.
    val stacked = androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.6f
    val button: @Composable () -> Unit = {
        FilledTonalButton(onClick = onUnsubscribe, modifier = Modifier.testTag("unsubscribe-${channel.authorId}")) {
            Text(stringResource(R.string.channel_subscribed), maxLines = 1)
        }
    }
    ListItem(
        modifier = modifier.clickable(onClick = onOpen),
        leadingContent = { ChannelAvatar(avatar, channel.author, 48.dp) },
        headlineContent = { Text(channel.author, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = if (stacked) button else null,
        trailingContent = if (stacked && menu == null) null else ({
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!stacked) button()
                menu?.invoke()
            }
        }),
    )
}
