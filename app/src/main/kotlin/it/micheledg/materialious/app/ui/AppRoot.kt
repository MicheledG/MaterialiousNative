package it.micheledg.materialious.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import it.micheledg.materialious.R
import it.micheledg.materialious.app.AppController
import it.micheledg.materialious.app.Screen
import it.micheledg.materialious.app.data.AddProfileController
import it.micheledg.materialious.app.data.AddState
import it.micheledg.materialious.app.data.AppContainer
import it.micheledg.materialious.app.data.ProfileScope
import it.micheledg.materialious.app.profiles.PinResult
import it.micheledg.materialious.channel.ChannelActions
import it.micheledg.materialious.channel.ChannelRoute
import it.micheledg.materialious.data.VideoRef
import it.micheledg.materialious.network.SyncedSettings
import it.micheledg.materialious.playlists.AddToPlaylistSheet
import it.micheledg.materialious.playlists.PlaylistActions
import it.micheledg.materialious.playlists.PlaylistRoute
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBar
import androidx.compose.ui.Modifier
import it.micheledg.materialious.settings.SettingsState
import it.micheledg.materialious.settings.ThemeMode
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable

@Serializable
data class TabKey(val tab: Tab) : NavKey

@Serializable
data class WatchKey(val videoId: String) : NavKey

@Serializable
data class ChannelKey(val channelId: String) : NavKey

@Serializable
data class PlaylistKey(val playlistId: String) : NavKey

@Serializable
data object SettingsKey : NavKey

@Composable
fun AppRoot(container: AppContainer, controller: AppController) {
    val screen by controller.screen.collectAsState()
    val scope by container.scope.collectAsState()
    val look by (scope?.settingsState ?: kotlinx.coroutines.flow.flowOf(SettingsState())).collectAsState(SettingsState())
    val registry by container.registry.state.collectAsState()
    MaterialiousTheme(dark = when (look.themeMode) { ThemeMode.System -> null; ThemeMode.Light -> false; ThemeMode.Dark -> true }, dynamic = look.dynamicColor) {
        when (val s = screen) {
            Screen.Picker -> ProfilePickerScreen(registry.profiles, onPick = { controller.choose(it.id) }, onAdd = controller::startAdd)
            is Screen.Pin -> {
                val profile = registry.profiles.firstOrNull { it.id == s.profileId }
                if (profile == null) controller.cancel() else {
                    var message by remember(s) { mutableStateOf<String?>(null) }
                    PinHost(profile = profile, onSubmit = { pin ->
                        when (val r = controller.submitPin(profile.id, pin)) {
                            PinResult.Ok -> Unit
                            is PinResult.Wrong -> message = "wrong:${r.attemptsLeftBeforeWait}"
                            is PinResult.Locked -> message = "locked:${((r.untilMillis - System.currentTimeMillis()) / 1000).coerceAtLeast(1)}"
                        }
                    }, rawMessage = message, onCancel = controller::picker)
                }
            }
            is Screen.Add -> AddProfileHost(container, controller, first = s.first)
            Screen.Main -> scope?.let { MainHost(it, container, controller) }
        }
    }
}

@Composable
private fun PinHost(profile: it.micheledg.materialious.app.profiles.Profile, onSubmit: (String) -> Unit, rawMessage: String?, onCancel: () -> Unit) {
    val message = rawMessage?.let {
        val n = it.substringAfter(':').toLong().toInt()
        if (it.startsWith("wrong")) stringResource(R.string.pin_wrong, n) else stringResource(R.string.pin_locked, n)
    }
    PinScreen(profile, message, onSubmit, onCancel)
}

@Composable
private fun AddProfileHost(container: AppContainer, controller: AppController, first: Boolean) {
    val coroutines = rememberCoroutineScope()
    val add = remember { AddProfileController(coroutines, container.registry, container.http) }
    val state by add.state.collectAsState()
    DisposableEffect(Unit) { onDispose { add.stop() } }
    LaunchedEffect(state) { (state as? AddState.Added)?.let { controller.added(it.profile.id) } }
    BackHandler(enabled = !first || state is AddState.Code) {
        if (state is AddState.Code) add.back() else controller.cancel()
    }
    when (val s = state) {
        is AddState.Server -> AddServerScreen(s.busy, s.problem, first, onConnect = add::connect, onCancel = controller::cancel)
        is AddState.Code -> QuickConnectCodeScreen(s.server, s.code, onBack = add::back)
        is AddState.Added -> Unit
    }
}

@Composable
private fun MainHost(scope: ProfileScope, container: AppContainer, controller: AppController) {
    key(scope.profile.id) {
        // The tab the profile opens on is read once, before the first screen is built.
        var startTab by remember(scope) { mutableStateOf<Tab?>(null) }
        LaunchedEffect(scope) { startTab = scope.localPrefs.values.first().startTab.let { Tab.valueOf(it.name) } }
        startTab?.let { MainContent(scope, container, controller, it) }
    }
}

@Composable
private fun MainContent(scope: ProfileScope, container: AppContainer, controller: AppController, start: Tab) {
    run {
        val registry by container.registry.state.collectAsState()
        val settings by scope.settings.collectAsState(SyncedSettings())
        val feed by scope.feed.state.collectAsState()
        // The live profile record: a PIN set from the You tab shows at once.
        val profile = registry.profiles.firstOrNull { it.id == scope.profile.id } ?: scope.profile
        LaunchedEffect(scope) {
            scope.refreshSettings()
            scope.feed.refresh()
        }
        // Hoisted so the feed keeps its place across tab switches and a visit to a video.
        val feedGrid = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
        val backStack = rememberNavBackStack(TabKey(start))
        val top = backStack.lastOrNull()
        val currentTab = (top as? TabKey)?.tab
        fun selectTab(tab: Tab) {
            backStack.clear()
            backStack.add(TabKey(tab))
        }
        val services = remember(scope, settings) { scope.dataServices(settings) }
        var saveTarget by remember(scope) { mutableStateOf<VideoRef?>(null) }
        val actions = ShellActions(
            onRefresh = { scope.feed.refresh() },
            onLoadMore = { scope.feed.loadMore() },
            // From a watch page a related video replaces it, so one player is ever up and back leaves the stack as it was.
            onOpenVideo = { id -> if (backStack.lastOrNull() is WatchKey) backStack[backStack.lastIndex] = WatchKey(id) else backStack.add(WatchKey(id)) },
            onOpenChannel = { backStack.add(ChannelKey(it)) },
            onOpenPlaylist = { backStack.add(PlaylistKey(it)) },
            onOpenSettings = { if (backStack.lastOrNull() !is SettingsKey) backStack.add(SettingsKey) },
            onAddToPlaylist = if (services.playlists.providers.isNotEmpty()) ({ saveTarget = it }) else null,
            onSwitchProfile = { controller.choose(it.id) },
            onAddProfile = controller::startAdd,
            onSetPin = { container.registry.setPin(profile.id, it) },
            onClearPin = { container.registry.clearPin(profile.id) },
            onRemoveProfile = { controller.remove(profile.id) },
        )
        saveTarget?.let { AddToPlaylistSheet(services, it, onDismiss = { saveTarget = null }) }
        TabSuite(currentTab, onSelect = ::selectTab) {
            NavDisplay(
                backStack = backStack,
                onBack = { if (backStack.size > 1) backStack.removeLastOrNull() else if (currentTab != Tab.Subscriptions) selectTab(Tab.Subscriptions) },
                entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator(), rememberViewModelStoreNavEntryDecorator()),
                entryProvider = entryProvider {
                    entry<TabKey> { key ->
                        TabScreen(key.tab, profile, registry.profiles, settings, feed, actions, services = services, feedGrid = feedGrid)
                    }
                    entry<WatchKey> { key ->
                        WatchHost(scope, settings, services, key.videoId, actions.video, onBack = { backStack.removeLastOrNull() })
                    }
                    entry<SettingsKey> {
                        SettingsHost(scope, container, controller, profile, registry.profiles, onBack = { backStack.removeLastOrNull() })
                    }
                    entry<ChannelKey> { key ->
                        DetailScaffold(onBack = { backStack.removeLastOrNull() }) { padding ->
                            ChannelRoute(services, key.channelId, ChannelActions(actions.video, actions.onOpenPlaylist), Modifier.padding(padding))
                        }
                    }
                    entry<PlaylistKey> { key ->
                        DetailScaffold(onBack = { backStack.removeLastOrNull() }) { padding ->
                            PlaylistRoute(services, key.playlistId, PlaylistActions(actions.video, onDeleted = { backStack.removeLastOrNull() }), Modifier.padding(padding))
                        }
                    }
                },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailScaffold(onBack: () -> Unit, content: @Composable (PaddingValues) -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back)) } },
            )
        },
        content = content,
    )
}

/** The bar on a phone, the rail on a wider window; hidden (`null`) while a full-screen destination is up. */
@Composable
fun TabSuite(current: Tab?, onSelect: (Tab) -> Unit, content: @Composable () -> Unit) {
    // Labels do not fit five items at large text sizes; icons alone then, with a content description.
    val showLabels = androidx.compose.ui.platform.LocalDensity.current.fontScale < 1.5f
    NavigationSuiteScaffold(
        layoutType = if (current == null) NavigationSuiteType.None else NavigationSuiteScaffoldDefaults.calculateFromAdaptiveInfo(currentWindowAdaptiveInfo()),
        navigationSuiteItems = {
            Tab.entries.forEach { tab ->
                item(
                    selected = tab == current,
                    onClick = { onSelect(tab) },
                    icon = { Icon(tab.icon, contentDescription = if (showLabels) null else stringResource(tab.navLabel)) },
                    label = if (showLabels) ({ Text(stringResource(tab.navLabel), maxLines = 1) }) else null,
                )
            }
        },
    ) { content() }
}
