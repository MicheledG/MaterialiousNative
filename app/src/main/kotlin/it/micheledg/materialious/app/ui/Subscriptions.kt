package it.micheledg.materialious.app.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import it.micheledg.materialious.app.data.FeedState
import it.micheledg.materialious.data.Thumbs
import it.micheledg.materialious.network.FeedVideo
import it.micheledg.materialious.network.SyncedSettings
import it.micheledg.materialious.ui.VideoCardModel
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import it.micheledg.materialious.R
import it.micheledg.materialious.data.DataServices
import it.micheledg.materialious.data.Subscription
import it.micheledg.materialious.ui.ChannelAvatar
import it.micheledg.materialious.ui.Placeholder

/** Channels most recently heard from first, by the loaded feed; the rest follow by name. */
fun orderChannels(channels: List<Subscription>, videos: List<FeedVideo>): List<Subscription> {
    val latest = HashMap<String, Long>()
    videos.forEach { v -> if (v.published > (latest[v.authorId] ?: -1L)) latest[v.authorId] = v.published }
    return channels.sortedWith(compareByDescending<Subscription> { latest[it.authorId] ?: -1L }.thenBy { it.author.lowercase() })
}

/** The videos of one channel when [selected] is set, otherwise all of them. */
fun videosOf(videos: List<FeedVideo>, selected: String?): List<FeedVideo> =
    if (selected == null) videos else videos.filter { it.authorId == selected }

/**
 * The Subscriptions tab, as in the YouTube app: a strip of the channels followed above their latest videos. A tap on
 * a channel narrows the feed to it, a second tap goes back, and "All" lists every channel to open one.
 */
@Composable
fun SubscriptionsTab(
    services: DataServices,
    settings: SyncedSettings,
    serverUrl: String,
    feed: FeedState,
    actions: ShellActions,
    grid: LazyGridState = rememberLazyGridState(),
) {
    val channels by produceState<List<Subscription>?>(null, services) {
        value = try { services.subscriptions.list() } catch (e: kotlin.coroutines.cancellation.CancellationException) { throw e } catch (e: Exception) { emptyList() }
    }
    SubscriptionsFeed(channels.orEmpty(), settings, serverUrl, feed, actions, grid)
}

@Composable
fun SubscriptionsFeed(
    channels: List<Subscription>,
    settings: SyncedSettings,
    serverUrl: String,
    feed: FeedState,
    actions: ShellActions,
    grid: LazyGridState = rememberLazyGridState(),
    allOpen: Boolean = false,
) {
    val instance = settings.feedInstance ?: serverUrl
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var all by rememberSaveable { mutableStateOf(allOpen) }
    var filter by rememberSaveable { mutableStateOf(FeedFilter.All) }
    val avatars = remember(feed.videos, instance) {
        feed.videos.associate { v -> v.authorId to Thumbs.avatar(v.toItem(true).authorThumbnails, instance) }
    }
    val ordered = remember(channels, feed.videos) { orderChannels(channels, feed.videos) }
    val now = System.currentTimeMillis() / 1000
    val mine = videosOf(feed.videos, selected)
    val shown = if (filter == FeedFilter.All) mine else mine.filter { filter.accepts(it, now) }
    val cards = shown.map { VideoCardModel.from(it.toItem(settings.displayThumbnailAvatars), instance) }
    val chips = FeedFilter.entries.filter { !settings.hideShorts || it != FeedFilter.Shorts }
    FeedContent(
        feed, cards, actions.onRefresh,
        { if ((selected == null && filter == FeedFilter.All) || feed.videos.size < 150) actions.onLoadMore() },
        actions.video, grid = grid, filter = filter,
        filters = if (feed.videos.isEmpty()) emptyList() else chips, onFilter = { filter = it },
        header = if (ordered.isEmpty()) null else {
            { ChannelStrip(ordered, avatars, selected, onSelect = { id -> selected = if (selected == id) null else id }, onAll = { all = true }) }
        },
    )
    if (all) ChannelsSheet(ordered, avatars, actions.onOpenChannel, onDismiss = { all = false })
}

/** Avatars with the name under each, and "All" at the end; the selected channel gets a ring and the primary colour. */
@Composable
fun ChannelStrip(
    channels: List<Subscription>,
    avatars: Map<String, String?>,
    selected: String?,
    onSelect: (String) -> Unit,
    onAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        LazyRow(Modifier.weight(1f), contentPadding = PaddingValues(start = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items(channels, key = { it.authorId }) { ch ->
                val on = ch.authorId == selected
                Column(
                    Modifier.width(76.dp).clip(MaterialTheme.shapes.medium)
                        .selectable(selected = on, role = Role.RadioButton, onClick = { onSelect(ch.authorId) })
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    ChannelAvatar(
                        avatars[ch.authorId], ch.author, 56.dp,
                        Modifier.then(if (on) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, CircleShape) else Modifier),
                    )
                    Text(
                        ch.author, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
        TextButton(onClick = onAll, modifier = Modifier.padding(top = 12.dp).testTag("channels-all")) { Text(stringResource(R.string.filter_all), maxLines = 1) }
    }
}

/** Every channel followed, in a sheet; a tap opens the channel. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelsSheet(channels: List<Subscription>, avatars: Map<String, String?>, onOpenChannel: (String) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        ChannelList(channels, avatars, { onDismiss(); onOpenChannel(it) })
    }
}

/** The channels as rows: picture, name; a tap opens the channel. */
@Composable
fun ChannelList(channels: List<Subscription>, avatars: Map<String, String?>, onOpenChannel: (String) -> Unit, state: LazyListState = rememberLazyListState()) {
    if (channels.isEmpty()) { Placeholder(stringResource(R.string.subscriptions_empty)); return }
    LazyColumn(Modifier.fillMaxSize(), state = state) {
        items(channels, key = { it.authorId }) { ch ->
            ListItem(
                modifier = Modifier.clickable { onOpenChannel(ch.authorId) },
                leadingContent = { ChannelAvatar(avatars[ch.authorId], ch.author, 48.dp) },
                headlineContent = { Text(ch.author, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            )
        }
    }
}
