package it.micheledg.materialious.app.ui

import it.micheledg.materialious.ui.LocalPictureInPicture
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Badge
import androidx.compose.material3.TextButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.stateDescription
import it.micheledg.materialious.app.data.SeenUploads
import it.micheledg.materialious.feed.ChannelOrderMode
import it.micheledg.materialious.feed.OrderChannel
import it.micheledg.materialious.feed.Ranker
import it.micheledg.materialious.feed.Profile as FeedProfile
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.repeatOnLifecycle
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

/** The menu text of each order of the channels. */
private val ChannelOrderMode.label: Int
    get() = when (this) {
        ChannelOrderMode.Relevant -> R.string.channels_sort_relevant
        ChannelOrderMode.New -> R.string.channels_sort_new
        ChannelOrderMode.Name -> R.string.channels_sort_name
    }

/** How the channels are ordered wherever they are listed: the chosen [mode] over the Home profile, as of [nowSeconds]. */
class ChannelListOrder(
    val mode: ChannelOrderMode = ChannelOrderMode.Relevant,
    val profile: FeedProfile = FeedProfile.EMPTY,
    val nowSeconds: Long = System.currentTimeMillis() / 1000,
) {
    /** [channels] in order; the unseen dot's state ([seen]) and the newest upload of each ([videos]) are the strip's own. */
    fun apply(channels: List<Subscription>, videos: List<FeedVideo>, seen: SeenUploads): List<Subscription> {
        val latest = latestUploads(videos)
        val unique = channels.distinctBy { it.authorId }
        val byId = unique.associateBy { it.authorId }
        val input = unique.map { OrderChannel(it.authorId, it.author, latest[it.authorId]?.let { s -> s * 1000 }, seen.isNew(it.authorId, latest[it.authorId] ?: 0L)) }
        return Ranker.orderChannels(input, profile, nowSeconds * 1000, mode).mapNotNull { byId[it] }
    }
}

/** What the channel order needs from the app: the Home profile it reads, and how a pick is saved to the account. */
class ChannelOrderingStore(val profile: FeedProfile, val set: (ChannelOrderMode) -> Unit)

val LocalChannelOrdering = androidx.compose.runtime.staticCompositionLocalOf<ChannelOrderingStore?> { null }

/** The channels whose name holds [query], in the given order; a blank query keeps all. */
fun filterChannels(channels: List<Subscription>, query: String): List<Subscription> {
    val q = query.trim()
    return if (q.isEmpty()) channels else channels.filter { it.author.contains(q, ignoreCase = true) }
}

/** The feed (with the channel strip over it) and the full list of channels one step in. */
enum class SubscriptionsMode { Channels, Videos }

/** Asks for the channel pictures not known yet, in the given order, while it is left running. */
fun interface AvatarFill {
    suspend fun run(channelIds: () -> List<String>)
}

val LocalAvatarFill = androidx.compose.runtime.staticCompositionLocalOf<AvatarFill?> { null }

/** The Subscriptions tab, wired to the profile: the channels it follows, and the plain feed of their videos. */
@Composable
fun SubscriptionsTab(
    services: DataServices,
    settings: SyncedSettings,
    serverUrl: String,
    feed: FeedState,
    actions: ShellActions,
    grid: LazyGridState = rememberLazyGridState(),
    mode: SubscriptionsMode? = null,
    onMode: (SubscriptionsMode) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val controller = remember(services) {
        ChannelsController(
            scope, services.subscriptions::list, services.subscriptions::subscribe, services.subscriptions::unsubscribe,
            writes = actions.writes ?: scope, onFailed = actions.onNotSaved,
            known = services.subscriptions.known,
        )
    }
    LaunchedEffect(controller) {
        controller.refresh(quiet = controller.state.value.channels != null)
        // Followed or left elsewhere, or by a change made here before the tab was left.
        services.subscriptions.changes.drop(1).collect { controller.refresh(quiet = true) }
    }
    val state by controller.state.collectAsState()
    val prefs = LocalSeenUploads.current
    val seen by (prefs?.flow ?: remember { kotlinx.coroutines.flow.flowOf(SeenUploads.None) }).collectAsState(SeenUploads.None)
    val ordering = LocalChannelOrdering.current
    val order = remember(settings.subscriptionsOrder, ordering?.profile) {
        ChannelListOrder(ChannelOrderMode.of(settings.subscriptionsOrder), ordering?.profile ?: FeedProfile.EMPTY)
    }
    val unsubscribedFrom = stringResource(R.string.channel_unsubscribed)
    val undo = stringResource(R.string.undo)
    val fill = LocalAvatarFill.current
    val strip = remember(state.channels, feed.videos, seen, order) { order.apply(state.channels.orEmpty(), feed.videos, seen).map { it.authorId } }
    val latestStrip by rememberUpdatedState(strip)
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(fill, lifecycle) {
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            snapshotFlow { latestStrip }.collect { fill?.run { latestStrip } }
        }
    }
    SubscriptionsScreen(
        state, settings, serverUrl, feed, actions, grid,
        onRefreshChannels = { controller.refresh() }, mode = mode, onMode = onMode,
        seen = seen, onSeen = { id -> scope.launch { prefs?.mark?.invoke(id, System.currentTimeMillis() / 1000) } },
        order = order, onOrder = { ordering?.set?.invoke(it) },
        onUnsubscribe = { ch ->
            // The message first: a refusal replaces it.
            actions.onUndoable(String.format(unsubscribedFrom, ch.author), undo) { controller.restore(ch) }
            controller.remove(ch)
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
    initialMode: SubscriptionsMode = SubscriptionsMode.Videos,
    initialQuery: String = "",
    seen: SeenUploads = SeenUploads.None,
    onSeen: (String) -> Unit = {},
    order: ChannelListOrder = ChannelListOrder(),
    onOrder: (ChannelOrderMode) -> Unit = {},
    initialSortOpen: Boolean = false,
    /** Set when the host holds which page is up (it draws the bar of the feed, so it must know); null keeps it here. */
    mode: SubscriptionsMode? = null,
    onMode: (SubscriptionsMode) -> Unit = {},
) {
    var own by rememberSaveable { mutableStateOf(initialMode) }
    val page = mode ?: own
    val open: (SubscriptionsMode) -> Unit = { own = it; onMode(it) }
    // As in YouTube, the feed is the page and the channels are one step in: "All" at the end of the strip opens them.
    androidx.activity.compose.BackHandler(enabled = page == SubscriptionsMode.Channels) { open(SubscriptionsMode.Videos) }
    when (page) {
        SubscriptionsMode.Channels -> Column(Modifier.fillMaxSize()) {
            TopAppBar(
                title = { Text(stringResource(R.string.subscriptions_channels), maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = { open(SubscriptionsMode.Videos) }, modifier = Modifier.testTag("channels-back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(it.micheledg.materialious.ui.R.string.back))
                    }
                },
                windowInsets = androidx.compose.foundation.layout.WindowInsets(0),
            )
            Box(Modifier.weight(1f).fillMaxWidth()) { ChannelsPane(state, settings, serverUrl, feed.videos, actions, onRefreshChannels, onUnsubscribe, initialQuery, seen, order, onOrder, initialSortOpen) }
        }
        SubscriptionsMode.Videos -> SubscriptionsVideos(
            state, settings, serverUrl, feed, actions, grid, seen, onSeen, order, onAll = { open(SubscriptionsMode.Channels) },
        )
    }
}

/** The name grows with the text size, so the cell does too: at the largest sizes a fixed cell cut every name to three letters. */
@Composable
private fun stripCell() = 76.dp * androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceIn(1f, 2f)

/** The channel strip over the feed, as in YouTube: a picture and a name each, a dot where there is something unseen, "All" at the end. */
@Composable
private fun ChannelStrip(
    channels: List<Subscription>,
    videos: List<FeedVideo>,
    instance: String,
    seen: SeenUploads,
    order: ChannelListOrder,
    onOpen: (String) -> Unit,
    onAll: () -> Unit,
    edge: Boolean,
    onAdd: (() -> Unit)? = null,
) {
    val ordered = remember(channels, videos, seen, order) { order.apply(channels, videos, seen) }
    val latest = remember(videos) { latestUploads(videos) }
    val avatars = remember(videos, instance) { videos.associate { v -> v.authorId to Thumbs.avatar(v.toItem(true).authorThumbnails, instance) } }
    val newVideos = stringResource(R.string.channel_new_videos)
    val cell = stripCell()
    LazyRow(
        Modifier.testTag("channel-strip"),
        contentPadding = PaddingValues(horizontal = if (edge) 12.dp else 0.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items(ordered, key = { it.authorId }, contentType = { "channel" }) { ch ->
            val fresh = seen.isNew(ch.authorId, latest[ch.authorId] ?: 0L)
            Column(
                Modifier.width(cell).clip(MaterialTheme.shapes.medium)
                    .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = { onOpen(ch.authorId) })
                    .padding(vertical = 8.dp, horizontal = 4.dp)
                    .semantics { if (fresh) stateDescription = newVideos }
                    .testTag(if (fresh) "strip-new-${ch.authorId}" else "strip-${ch.authorId}"),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box {
                    ChannelAvatar(avatars[ch.authorId], ch.authorId, ch.author, 56.dp)
                    if (fresh) Badge(Modifier.align(Alignment.TopEnd).size(12.dp))
                }
                Text(
                    ch.author, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                    fontWeight = if (fresh) androidx.compose.ui.text.font.FontWeight.Bold else null,
                )
            }
        }
        item(key = "all") {
            Box(Modifier.width(cell).heightIn(min = 48.dp).padding(vertical = 8.dp), contentAlignment = Alignment.TopCenter) {
                TextButton(onClick = onAll, modifier = Modifier.testTag("strip-all")) { Text(stringResource(R.string.subscriptions_all), maxLines = 1) }
            }
        }
        onAdd?.let { add ->
            item(key = "add") {
                Box(Modifier.heightIn(min = 48.dp).padding(vertical = 8.dp), contentAlignment = Alignment.TopCenter) {
                    TextButton(onClick = add, modifier = Modifier.testTag("strip-add")) { Text(stringResource(R.string.channels_add), maxLines = 1) }
                }
            }
        }
    }
}

/** The newest upload time of each channel in the loaded feed, in epoch seconds. */
fun latestUploads(videos: List<FeedVideo>): Map<String, Long> {
    val latest = HashMap<String, Long>()
    videos.forEach { v -> if (v.published > (latest[v.authorId] ?: 0L)) latest[v.authorId] = v.published }
    return latest
}

/** Where the Subscriptions tab reads and writes what the viewer has seen; null where nothing is kept (previews). */
class SeenUploadsStore(val flow: kotlinx.coroutines.flow.Flow<SeenUploads>, val mark: suspend (String, Long) -> Unit)

val LocalSeenUploads = androidx.compose.runtime.staticCompositionLocalOf<SeenUploadsStore?> { null }

/** What Home was before it was diversified: the videos of the channels followed, newest first, whoever uploads most. */
@Composable
private fun SubscriptionsVideos(
    state: ChannelsState,
    settings: SyncedSettings,
    serverUrl: String,
    feed: FeedState,
    actions: ShellActions,
    grid: LazyGridState,
    seen: SeenUploads,
    onSeen: (String) -> Unit,
    order: ChannelListOrder,
    onAll: () -> Unit,
) {
    val instance = settings.feedInstance ?: serverUrl
    var filter by rememberSaveable { mutableStateOf(FeedFilter.All) }
    val now = System.currentTimeMillis() / 1000
    // The chips about watching read the history: ask for what the feed holds, and the list follows as the answers land.
    val watch = it.micheledg.materialious.ui.LocalWatchProgress.current
    val fractions by (watch?.fractions ?: remember { kotlinx.coroutines.flow.MutableStateFlow(emptyMap()) }).collectAsState()
    LaunchedEffect(watch, filter.needsProgress, feed.videos.size) { if (filter.needsProgress) feed.videos.forEach { watch?.want(it.videoId) } }
    val shown = if (filter == FeedFilter.All) feed.videos else feed.videos.filter { filter.accepts(it, now, fractions[it.videoId] ?: 0f) }
    val cards = remember(shown, instance, settings.displayThumbnailAvatars) { shown.map { VideoCardModel.from(it.toItem(settings.displayThumbnailAvatars), instance) } }
    val chips = FeedFilter.entries.filter { (!settings.hideShorts || it != FeedFilter.Shorts) && (!it.needsProgress || watch?.available == true) }
    FeedContent(
        feed, cards, actions.onRefresh,
        { if (filter == FeedFilter.All || feed.videos.size < it.micheledg.materialious.app.data.FEED_NARROW_MAX) actions.onLoadMore() },
        actions.video, grid = grid, filter = filter,
        filters = if (feed.videos.isEmpty()) emptyList() else chips, onFilter = { filter = it },
        onRetry = actions.onRetryFeed, onSearch = actions.onOpenSearch,
        header = {
            val channels = state.channels
            // The strip keeps its place while the channels are read, so the videos do not jump down under a finger.
            if (channels == null) it.micheledg.materialious.ui.ChannelStripSkeleton(stripCell())
            else {
                ChannelStrip(
                    channels, feed.videos, instance, seen, order, onOpen = { onSeen(it); actions.onOpenChannel(it) }, onAll = onAll, edge = true,
                    // Nothing followed yet: adding one is offered here. After a failed read, "All" leads to the retry.
                    onAdd = actions.onAddChannel.takeIf { channels.isEmpty() && !state.failed },
                )
            }
        },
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
    seen: SeenUploads,
    order: ChannelListOrder,
    onOrder: (ChannelOrderMode) -> Unit,
    initialSortOpen: Boolean,
    list: LazyListState = rememberLazyListState(),
) {
    val instance = settings.feedInstance ?: serverUrl
    var query by rememberSaveable { mutableStateOf(initialQuery) }
    val avatars = remember(videos, instance) {
        videos.associate { v -> v.authorId to Thumbs.avatar(v.toItem(true).authorThumbnails, instance) }
    }
    val channels = state.channels
    val shown = remember(channels, videos, seen, order, query) { filterChannels(order.apply(channels.orEmpty(), videos, seen), query) }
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
                    SortMenu(order.mode, initialSortOpen, onOrder)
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
                channels == null -> item(key = "loading") { it.micheledg.materialious.ui.ChannelsSkeleton() }
                state.failed && channels.isEmpty() -> item(key = "failed") { ChannelsFailed(onRefresh) }
                channels.isEmpty() -> item(key = "empty") { Placeholder(stringResource(R.string.subscriptions_empty), icon = Icons.Filled.Subscriptions) }
                shown.isEmpty() -> item(key = "none") { Placeholder(stringResource(R.string.channels_none_match), icon = Icons.Filled.SearchOff) }
                else -> items(shown, key = { it.authorId }, contentType = { "channel" }) { ch ->
                    ChannelRow(ch, avatars[ch.authorId], onOpen = { actions.onOpenChannel(ch.authorId) }, onUnsubscribe = { onUnsubscribe(ch) }, home = actions.home)
                }
            }
        }
    }
}

@Composable
private fun SortMenu(order: ChannelOrderMode, initiallyOpen: Boolean, onSelect: (ChannelOrderMode) -> Unit) {
    var open by rememberSaveable { mutableStateOf(initiallyOpen) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.testTag("channels-sort")) {
            Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = stringResource(R.string.channels_sort))
        }
        DropdownMenu(expanded = open && !LocalPictureInPicture.current, onDismissRequest = { open = false }) {
            ChannelOrderMode.entries.forEach { o ->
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

/** A channel followed: its picture and name open it, the bell holds what is shown of it and Unsubscribe. */
@Composable
fun ChannelRow(channel: Subscription, avatar: String?, onOpen: () -> Unit, onUnsubscribe: () -> Unit, modifier: Modifier = Modifier, home: HomeActions = HomeActions()) {
    ListItem(
        modifier = modifier.clickable(onClick = onOpen),
        leadingContent = { ChannelAvatar(avatar, channel.authorId, channel.author, 48.dp) },
        headlineContent = { Text(channel.author, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        trailingContent = { ChannelMenu(channel, home, onUnsubscribe = onUnsubscribe) },
    )
}
