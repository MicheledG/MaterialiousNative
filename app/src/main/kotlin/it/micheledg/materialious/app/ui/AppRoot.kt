package it.micheledg.materialious.app.ui

import android.app.Application
import androidx.activity.compose.BackHandler
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.ui.text.style.TextOverflow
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
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import it.micheledg.materialious.R
import it.micheledg.materialious.app.AppController
import it.micheledg.materialious.app.PlayerScreen
import it.micheledg.materialious.app.PlayerViewModel
import it.micheledg.materialious.app.Screen
import it.micheledg.materialious.app.data.AddProfileController
import it.micheledg.materialious.app.data.AddState
import it.micheledg.materialious.app.data.AppContainer
import it.micheledg.materialious.app.data.ProfileScope
import it.micheledg.materialious.app.profiles.PinResult
import it.micheledg.materialious.network.SyncedSettings
import kotlinx.serialization.Serializable

@Serializable
data class TabKey(val tab: Tab) : NavKey

@Serializable
data class WatchKey(val videoId: String) : NavKey

@Composable
fun AppRoot(container: AppContainer, controller: AppController) {
    val screen by controller.screen.collectAsState()
    val scope by container.scope.collectAsState()
    val settings by (scope?.settings ?: kotlinx.coroutines.flow.flowOf(SyncedSettings())).collectAsState(SyncedSettings())
    val registry by container.registry.state.collectAsState()
    MaterialiousTheme(dark = settings.darkMode) {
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
        val app = LocalContext.current.applicationContext as Application
        val registry by container.registry.state.collectAsState()
        val settings by scope.settings.collectAsState(SyncedSettings())
        val feed by scope.feed.state.collectAsState()
        // The live profile record: a PIN set from the You tab shows at once.
        val profile = registry.profiles.firstOrNull { it.id == scope.profile.id } ?: scope.profile
        LaunchedEffect(scope) {
            scope.refreshSettings()
            scope.feed.refresh()
        }
        val backStack = rememberNavBackStack(TabKey(Tab.Subscriptions))
        val top = backStack.lastOrNull()
        val currentTab = (top as? TabKey)?.tab
        fun selectTab(tab: Tab) {
            backStack.clear()
            backStack.add(TabKey(tab))
        }
        val actions = ShellActions(
            onRefresh = { scope.feed.refresh() },
            onLoadMore = { scope.feed.loadMore() },
            onOpenVideo = { backStack.add(WatchKey(it)) },
            onSwitchProfile = { controller.choose(it.id) },
            onAddProfile = controller::startAdd,
            onSetPin = { container.registry.setPin(profile.id, it) },
            onClearPin = { container.registry.clearPin(profile.id) },
            onRemoveProfile = { controller.remove(profile.id) },
        )
        TabSuite(currentTab, onSelect = ::selectTab) {
            NavDisplay(
                backStack = backStack,
                onBack = { if (backStack.size > 1) backStack.removeLastOrNull() else if (currentTab != Tab.Subscriptions) selectTab(Tab.Subscriptions) },
                entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator(), rememberViewModelStoreNavEntryDecorator()),
                entryProvider = entryProvider {
                    entry<TabKey> { key ->
                        TabScreen(key.tab, profile, registry.profiles, settings, feed, actions)
                    }
                    entry<WatchKey> { key ->
                        val model: PlayerViewModel = viewModel(
                            key = "${profile.id}:${key.videoId}",
                            factory = viewModelFactory { initializer { PlayerViewModel(app, scope.backend, key.videoId) } },
                        )
                        PlayerScreen(model, onBack = { backStack.removeLastOrNull() })
                    }
                },
            )
        }
    }
}

/** The bar on a phone, the rail on a wider window; hidden (`null`) while a full-screen destination is up. */
@Composable
fun TabSuite(current: Tab?, onSelect: (Tab) -> Unit, content: @Composable () -> Unit) {
    NavigationSuiteScaffold(
        layoutType = if (current == null) NavigationSuiteType.None else NavigationSuiteScaffoldDefaults.calculateFromAdaptiveInfo(currentWindowAdaptiveInfo()),
        navigationSuiteItems = {
            Tab.entries.forEach { tab ->
                item(
                    selected = tab == current,
                    onClick = { onSelect(tab) },
                    icon = { Icon(tab.icon, contentDescription = null) },
                    label = { Text(stringResource(tab.navLabel), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
        },
    ) { content() }
}
