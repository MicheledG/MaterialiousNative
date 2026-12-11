package it.micheledg.materialious.app.ui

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
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import it.micheledg.materialious.app.profiles.Profile
import it.micheledg.materialious.app.profiles.ProfileRegistry
import it.micheledg.materialious.data.DataServices
import it.micheledg.materialious.data.VideoRef
import it.micheledg.materialious.history.HistoryRoute
import it.micheledg.materialious.network.SyncedSettings
import it.micheledg.materialious.playlists.PlaylistsRoute
import it.micheledg.materialious.search.SearchActions
import it.micheledg.materialious.search.SearchRoute
import it.micheledg.materialious.ui.VideoActions
import it.micheledg.materialious.ui.VideoCardModel
import kotlinx.serialization.Serializable

@Serializable
enum class Tab(val label: Int, val navLabel: Int, val icon: ImageVector) {
    Subscriptions(R.string.tab_subscriptions, R.string.nav_feed, Icons.Filled.Subscriptions),
    Search(R.string.tab_search, R.string.tab_search, Icons.Filled.Search),
    Playlists(R.string.tab_playlists, R.string.tab_playlists, Icons.AutoMirrored.Filled.PlaylistPlay),
    History(R.string.tab_history, R.string.tab_history, Icons.Filled.History),
    You(R.string.tab_you, R.string.tab_you, Icons.Filled.Person),
}

/** What the shell can ask of the app; the screens never reach into the registry or the network. */
class ShellActions(
    val onRefresh: () -> Unit = {},
    val onLoadMore: () -> Unit = {},
    val onOpenVideo: (String) -> Unit = {},
    val onSwitchProfile: (Profile) -> Unit = {},
    val onAddProfile: () -> Unit = {},
    val onSetPin: (String) -> Unit = {},
    val onClearPin: () -> Unit = {},
    val onRemoveProfile: () -> Unit = {},
    val onSelectTab: (Tab) -> Unit = {},
    val onOpenChannel: (String) -> Unit = {},
    val onOpenPlaylist: (String) -> Unit = {},
    val onOpenSettings: () -> Unit = {},
    /** Null hides "Add to playlist": the profile has no place to keep playlists. */
    val onAddToPlaylist: ((VideoRef) -> Unit)? = null,
) {
    val video: VideoActions get() = VideoActions(onOpen = onOpenVideo, onOpenChannel = onOpenChannel, onAddToPlaylist = onAddToPlaylist)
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
    services: DataServices? = null,
    feedGrid: androidx.compose.foundation.lazy.grid.LazyGridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState(),
    searchGrid: androidx.compose.foundation.lazy.grid.LazyGridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState(),
    historyGrid: androidx.compose.foundation.lazy.grid.LazyGridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState(),
    /** Counts taps on the tab already open: the list goes back to its top and the bar comes back. */
    reselect: Int = 0,
) {
    // Like YouTube, the bar slides away on the way down and returns on the first move back up.
    val barBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
    LaunchedEffect(reselect) {
        if (reselect == 0) return@LaunchedEffect
        barBehavior.state.heightOffset = 0f
        when (tab) {
            Tab.Subscriptions -> feedGrid.animateScrollToItem(0)
            Tab.Search -> searchGrid.animateScrollToItem(0)
            Tab.History -> historyGrid.animateScrollToItem(0)
            else -> Unit
        }
    }
    Scaffold(
        modifier = Modifier.nestedScroll(barBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                scrollBehavior = barBehavior,
                title = {
                    // The feed follows YouTube: the mark, not a page title (the navigation bar names the tab).
                    if (tab == Tab.Subscriptions) {
                        Icon(
                            painterResource(R.drawable.ic_mark),
                            contentDescription = stringResource(R.string.app_name),
                            modifier = Modifier.height(28.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    } else if (tab != Tab.Search) {
                        Text(stringResource(tab.label))
                    }
                },
                actions = {
                    if (tab == Tab.Subscriptions) {
                        IconButton(onClick = { actions.onSelectTab(Tab.Search) }) {
                            Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.tab_search))
                        }
                    }
                    AvatarMenu(profile, profiles, actions, menuExpanded)
                },
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (tab) {
                Tab.Subscriptions -> {
                    val instance = settings.feedInstance ?: profile.serverUrl
                    var filter by rememberSaveable { mutableStateOf(FeedFilter.All) }
                    val now = System.currentTimeMillis() / 1000
                    val shown = if (filter == FeedFilter.All) feed.videos else feed.videos.filter { filter.accepts(it, now) }
                    val cards = shown.map { VideoCardModel.from(it.toItem(settings.displayThumbnailAvatars), instance) }
                    val chips = FeedFilter.entries.filter { settings.hideShorts.not() || it != FeedFilter.Shorts }
                    // A narrow filter would page through the whole feed to fill the screen; it stops at 150 loaded videos.
                    FeedContent(feed, cards, actions.onRefresh, { if (filter == FeedFilter.All || feed.videos.size < 150) actions.onLoadMore() }, actions.video, grid = feedGrid, filter = filter, filters = if (feed.videos.isEmpty()) emptyList() else chips, onFilter = { filter = it })
                }
                Tab.You -> YouScreen(profile, settings, actions)
                Tab.Search -> if (services != null) SearchRoute(services, SearchActions(actions.video, actions.onOpenPlaylist), state = searchGrid)
                Tab.Playlists -> if (services != null) PlaylistsRoute(services, actions.onOpenPlaylist)
                Tab.History -> if (services != null) HistoryRoute(services, actions.video, state = historyGrid)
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
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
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

@Composable
fun YouScreen(profile: Profile, settings: SyncedSettings, actions: ShellActions) {
    var pinDialog by rememberSaveable { mutableStateOf(false) }
    var removeDialog by rememberSaveable { mutableStateOf(false) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().verticalScroll(rememberScrollState())) {
        ListItem(
            leadingContent = { ProfileAvatar(profile, size = 48.dp) },
            headlineContent = { Text(profile.label) },
            supportingContent = { Text(profile.username) },
        )
        HorizontalDivider()
        ListItem(headlineContent = { Text(stringResource(R.string.you_server)) }, supportingContent = { Text(profile.serverUrl.substringAfter("://")) })
        ListItem(
            headlineContent = { Text(stringResource(R.string.you_invidious)) },
            supportingContent = {
                Text(settings.invidiousLink?.let { l -> listOf(l.username, (l.instance ?: settings.invidiousInstance)?.substringAfter("://")).filterNotNull().filter { it.isNotBlank() }.joinToString(" @ ") } ?: stringResource(R.string.you_invidious_not_linked))
            },
        )
        ListItem(
            headlineContent = { Text(stringResource(R.string.pin)) },
            trailingContent = {
                Switch(checked = profile.hasPin, onCheckedChange = { on -> if (on) pinDialog = true else actions.onClearPin() })
            },
        )
        HorizontalDivider()
        TextButton(onClick = { removeDialog = true }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error), modifier = Modifier.padding(8.dp)) {
            Text(stringResource(R.string.remove_profile))
        }
    }
    }
    if (pinDialog) SetPinDialog(onDismiss = { pinDialog = false }, onSave = { pinDialog = false; actions.onSetPin(it) })
    if (removeDialog) {
        AlertDialog(
            onDismissRequest = { removeDialog = false },
            title = { Text(profile.label) },
            text = { Text(stringResource(R.string.remove_profile_confirm)) },
            confirmButton = {
                TextButton(onClick = { removeDialog = false; actions.onRemoveProfile() }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text(stringResource(R.string.remove)) }
            },
            dismissButton = { TextButton(onClick = { removeDialog = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
fun SetPinDialog(onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var pin by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.set_pin)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = pin,
                    onValueChange = { v -> if (v.length <= 4 && v.all { it.isDigit() }) pin = v },
                    label = { Text(stringResource(R.string.pin)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                )
                Text(stringResource(R.string.pin_device_only), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(pin) }, enabled = ProfileRegistry.isValidPin(pin)) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
