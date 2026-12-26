package it.micheledg.materialious.app.ui

import it.micheledg.materialious.ui.LocalPictureInPicture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import it.micheledg.materialious.R
import it.micheledg.materialious.app.data.FeedState
import it.micheledg.materialious.app.data.HomeSignals
import it.micheledg.materialious.app.profiles.Profile
import it.micheledg.materialious.app.profiles.ProfileRegistry
import it.micheledg.materialious.data.DataServices
import it.micheledg.materialious.watch.VideoCommentsSheet
import it.micheledg.materialious.data.VideoRef
import it.micheledg.materialious.history.HistoryRoute
import it.micheledg.materialious.network.SyncedSettings
import it.micheledg.materialious.playlists.PlaylistsRoute
import it.micheledg.materialious.search.SearchActions
import it.micheledg.materialious.search.SearchRoute
import it.micheledg.materialious.player.ui.ShortsSession
import it.micheledg.materialious.ui.VideoActions
import it.micheledg.materialious.ui.VideoCardModel
import kotlinx.serialization.Serializable

/** The three places of the navigation bar, as in the YouTube app: the feed, the channels followed, and "You". */
@Serializable
enum class Tab(val label: Int, val icon: ImageVector) {
    Home(R.string.tab_home, Icons.Filled.Home),
    Shorts(R.string.tab_shorts, Icons.Filled.SmartDisplay),
    Subscriptions(R.string.tab_subscriptions, Icons.Filled.Subscriptions),
    You(R.string.tab_you, Icons.Filled.Person),
}

/** What the shell can ask of the app; the screens never reach into the registry or the network. */
class ShellActions(
    val onRefresh: () -> Unit = {},
    val onLoadMore: () -> Unit = {},
    /** The footer under a list whose last load failed: asks for that load again. */
    val onRetryFeed: () -> Unit = {},
    /** Home only: more suggestions (older seeds, more Takeout channels) for when the engine's list ends early. */
    val onLoadMoreHome: () -> Unit = {},
    val onOpenVideo: (String) -> Unit = {},
    /** Opens the Shorts viewer on a list, at the Short with this id. */
    val onOpenShorts: (ShortsList, videoId: String) -> Unit = { _, _ -> },
    /** The Short in view, for the history. */
    val onShortShown: (VideoRef) -> Unit = {},
    val onSwitchProfile: (Profile) -> Unit = {},
    val onAddProfile: () -> Unit = {},
    val onSetPin: (String) -> Unit = {},
    val onClearPin: () -> Unit = {},
    val onRemoveProfile: () -> Unit = {},
    val onSelectTab: (Tab) -> Unit = {},
    val onOpenChannel: (String) -> Unit = {},
    val onOpenPlaylist: (String) -> Unit = {},
    val onOpenSettings: () -> Unit = {},
    val onOpenSearch: () -> Unit = {},
    val onOpenHistory: () -> Unit = {},
    val onOpenPlaylists: () -> Unit = {},
    val onOpenWatchLater: () -> Unit = {},
    val onOpenRemote: () -> Unit = {},
    val onPlayOnTv: ((VideoRef) -> Unit)? = null,
    val onAddToTvQueue: ((VideoRef) -> Unit)? = null,
    /** Null hides "Add to playlist": the profile has no place to keep playlists. */
    val onAddToPlaylist: ((VideoRef) -> Unit)? = null,
    /** Null hides "Save to Watch later": the profile has no place to keep playlists. */
    val onSaveToWatchLater: ((VideoRef) -> Unit)? = null,
    /** Null hides the Like button on the watch page. */
    val likes: it.micheledg.materialious.ui.VideoLikes? = null,
    /** Null hides Play next and Add to queue. */
    val queueing: it.micheledg.materialious.ui.VideoQueueing? = null,
    /** Opens the Liked videos list. */
    val onOpenLiked: () -> Unit = {},
    /** Null hides "Not interested" and "Don't recommend channel": only Home offers them. */
    val onNotInterested: ((VideoRef) -> Unit)? = null,
    val onDontRecommendChannel: ((VideoRef) -> Unit)? = null,
    /** Null hides "Show more / less from this channel": only Home offers them. */
    val onShowMore: ((VideoRef) -> Unit)? = null,
    val onShowLess: ((VideoRef) -> Unit)? = null,
    /** What the feed engine has learned and how to steer it. */
    val home: HomeActions = HomeActions(),
    /** Subscriptions, "Add channel": the search, narrowed to channels. */
    val onAddChannel: () -> Unit = {},
    /** Tells the viewer what just happened, with one action to take it back. */
    val onUndoable: (message: String, action: String, onUndo: () -> Unit) -> Unit = { _, _, _ -> },
    /** Tells the viewer that the server did not take a change. */
    val onNotSaved: () -> Unit = {},
    /** For the changes that must finish although their screen is left; null (tests) runs them with the screen. */
    val writes: kotlinx.coroutines.CoroutineScope? = null,
) {
    // One instance, so a list that hands it to its cards does not redraw them all each time.
    val video: VideoActions by lazy { VideoActions(onOpen = onOpenVideo, onOpenChannel = onOpenChannel, onAddToPlaylist = onAddToPlaylist, onPlayOnTv = onPlayOnTv, onAddToTvQueue = onAddToTvQueue, onSaveToWatchLater = onSaveToWatchLater, likes = likes, queueing = queueing) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TabScreen(
    tab: Tab,
    profile: Profile,
    profiles: List<Profile>,
    settings: SyncedSettings,
    feed: FeedState,
    actions: ShellActions,
    menuExpanded: Boolean = false,
    /** What Home learns from the history. */
    home: HomeSignals = HomeSignals(),
    /** The clock of the ranking, epoch seconds; a screenshot sets it so the order stays put. */
    now: Long? = null,
    services: DataServices? = null,
    feedGrid: androidx.compose.foundation.lazy.grid.LazyGridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState(),
    subsGrid: androidx.compose.foundation.lazy.grid.LazyGridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState(),
    /** Counts taps on the tab already open: the list goes back to its top and the bar comes back. */
    reselect: Int = 0,
    /** The player of one Short, drawn by the page in view; the Shorts tab has none without it. */
    shortsPlayer: @Composable (videoId: String, Modifier) -> Unit = { _, _ -> },
    /** Fixtures for the You tab, which otherwise reads them from [services]. */
    youLists: List<it.micheledg.materialious.data.PlaylistSummary>? = null,
    youHistory: List<it.micheledg.materialious.data.HistoryEntry>? = null,
    /** Fixture for the Subscriptions tab, which otherwise reads the channels from [services]. */
    channels: it.micheledg.materialious.app.data.ChannelsState? = null,
    initialSubscriptionsMode: SubscriptionsMode = SubscriptionsMode.Videos,
    seen: it.micheledg.materialious.app.data.SeenUploads = it.micheledg.materialious.app.data.SeenUploads.None,
) {
    if (tab == Tab.Shorts) {
        ShortsTab(settings, profile.serverUrl, feed, actions, shortsPlayer, services)
        return
    }
    // Like YouTube, the bar slides away on the way down and returns on the first move back up.
    val barBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
    LaunchedEffect(reselect) {
        if (reselect == 0) return@LaunchedEffect
        barBehavior.state.heightOffset = 0f
        when (tab) {
            Tab.Home -> feedGrid.animateScrollToItem(0)
            Tab.Shorts -> Unit
            Tab.Subscriptions -> subsGrid.animateScrollToItem(0)
            Tab.You -> Unit
        }
    }
    // The list of channels is a page of its own, with its own bar and back.
    var subscriptionsMode by rememberSaveable { mutableStateOf(initialSubscriptionsMode) }
    val channelsPage = tab == Tab.Subscriptions && subscriptionsMode == SubscriptionsMode.Channels
    Scaffold(
        modifier = Modifier.nestedScroll(barBehavior.nestedScrollConnection),
        topBar = {
            if (!channelsPage) TopAppBar(
                scrollBehavior = barBehavior,
                title = {
                    // The feeds follow YouTube: the mark, not a page title (the navigation bar names the tab).
                    if (tab == Tab.Home || tab == Tab.Subscriptions) {
                        Icon(
                            painterResource(R.drawable.ic_mark),
                            contentDescription = stringResource(R.string.app_name),
                            modifier = Modifier.height(28.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    } else {
                        Text(stringResource(tab.label))
                    }
                },
                actions = {
                    IconButton(onClick = actions.onOpenRemote) {
                        Icon(Icons.Filled.Cast, contentDescription = stringResource(R.string.remote_open))
                    }
                    IconButton(onClick = actions.onOpenSearch) {
                        Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.tab_search))
                    }
                    // On You the header below carries the account, and Settings is the gear.
                    if (tab == Tab.You) {
                        IconButton(onClick = actions.onOpenSettings) {
                            Icon(Icons.Outlined.Settings, contentDescription = stringResource(R.string.settings))
                        }
                    } else {
                        AvatarMenu(profile, profiles, actions, menuExpanded)
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (tab) {
                Tab.Home -> HomeTab(settings, profile.serverUrl, feed, home, actions, feedGrid, nowSeconds = now)
                Tab.Subscriptions -> if (channels != null) {
                    SubscriptionsScreen(channels, settings, profile.serverUrl, feed, actions, subsGrid, mode = subscriptionsMode, onMode = { subscriptionsMode = it }, seen = seen)
                } else if (services != null) {
                    SubscriptionsTab(services, settings, profile.serverUrl, feed, actions, subsGrid, subscriptionsMode) { subscriptionsMode = it }
                }
                Tab.Shorts -> Unit
                Tab.You -> if (youLists != null || youHistory != null) YouContent(profile, profiles, services, actions, youLists.orEmpty(), youHistory.orEmpty()) else YouScreen(profile, profiles, services, actions)
            }
        }
    }
}

/** The avatar in the top bar: the profile in use, and a menu to switch to another, with no password. */
@Composable
fun AvatarMenu(profile: Profile, profiles: List<Profile>, actions: ShellActions, initiallyExpanded: Boolean = false) {
    var expanded by rememberSaveable { mutableStateOf(initiallyExpanded) }
    Box {
        IconButton(onClick = { expanded = true }) {
            ProfileAvatar(profile, size = 32.dp)
        }
        DropdownMenu(expanded = expanded && !LocalPictureInPicture.current, onDismissRequest = { expanded = false }) {
            profiles.forEach { p ->
                DropdownMenuItem(
                    text = { Text(p.label) },
                    leadingIcon = { ProfileAvatar(p, size = 32.dp) },
                    trailingIcon = {
                        when {
                            p.id == profile.id -> Icon(Icons.Filled.Check, contentDescription = stringResource(R.string.current_profile))
                            p.hasPin -> Icon(Icons.Filled.Lock, contentDescription = stringResource(R.string.pin))
                        }
                    },
                    onClick = { expanded = false; if (p.id != profile.id) actions.onSwitchProfile(p) },
                )
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(stringResource(R.string.settings)) },
                leadingIcon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                onClick = { expanded = false; actions.onOpenSettings() },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.add_profile)) },
                leadingIcon = { Icon(Icons.Filled.Add, contentDescription = null) },
                onClick = { expanded = false; actions.onAddProfile() },
            )
        }
    }
}


/** Shorts from the videos already loaded for the feed; more are asked for while there are none or near the last one. */
@Composable
private fun ShortsTab(
    settings: SyncedSettings,
    serverUrl: String,
    feed: FeedState,
    actions: ShellActions,
    player: @Composable (videoId: String, Modifier) -> Unit,
    services: DataServices?,
) {
    val instance = settings.feedInstance ?: serverUrl
    val shorts = remember(feed.videos, instance, settings.displayThumbnailAvatars) {
        feed.videos.filter { it.isShort }.map { VideoCardModel.from(it.toItem(settings.displayThumbnailAvatars), instance) }
    }
    // The feed pages until it has a Short to show, and stops where the chips do.
    val morePagesDue = !feed.endReached && feed.videos.size < it.micheledg.materialious.app.data.FEED_NARROW_MAX
    // A failed page is not asked for again by itself: "Try again" does it.
    LaunchedEffect(shorts.isEmpty(), feed.videos.size, feed.loading, feed.endReached, feed.error) {
        if (shorts.isEmpty() && !feed.loading && morePagesDue && feed.error == null) actions.onLoadMore()
    }
    // With nothing to show yet, "no Shorts" is only said once loading has ended well.
    if (shorts.isEmpty()) {
        val error = feed.error
        if (error != null || feed.loading || feed.refreshing || morePagesDue) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (error != null) FeedProblem(error, actions.onRefresh) else CircularProgressIndicator()
            }
            return
        }
        // Without a picture there is nothing to play, and the status bar keeps the theme's icons.
        ShortsScreen(shorts, actions.video, {}, player)
        return
    }
    Box(Modifier.fillMaxSize()) {
        var muted by rememberSaveable { mutableStateOf(false) }
        ShortsSession(muted)
        ShortsScreen(
            shorts, actions.video, actions.onLoadMore, player, muted = muted, onMuted = { muted = !muted }, likes = actions.likes, onShown = actions.onShortShown,
            comments = services?.let { s -> { id, dismiss -> VideoCommentsSheet(s, id, dismiss) } },
        )
    }
}
