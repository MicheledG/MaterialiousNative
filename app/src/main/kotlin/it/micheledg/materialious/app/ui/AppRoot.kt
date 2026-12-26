package it.micheledg.materialious.app.ui

import it.micheledg.materialious.app.data.FeedError
import androidx.activity.compose.BackHandler
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import it.micheledg.materialious.ui.notice
import it.micheledg.materialious.ui.VideoActions
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import it.micheledg.materialious.player.QueueEntry
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import it.micheledg.materialious.R
import it.micheledg.materialious.app.AppController
import it.micheledg.materialious.app.NativeArgon2
import it.micheledg.materialious.app.Screen
import it.micheledg.materialious.app.data.AddProfileController
import it.micheledg.materialious.app.data.AddState
import it.micheledg.materialious.app.data.AppContainer
import it.micheledg.materialious.app.data.HomeRecommender
import it.micheledg.materialious.app.data.HomeSignals
import it.micheledg.materialious.app.data.LikesController
import it.micheledg.materialious.app.data.LinkCheck
import it.micheledg.materialious.app.data.LinkResult
import it.micheledg.materialious.app.data.QrLinkFlow
import it.micheledg.materialious.app.data.HomeAway
import it.micheledg.materialious.app.data.HomeSources
import it.micheledg.materialious.data.InnertubeLists
import it.micheledg.materialious.feed.Home
import it.micheledg.materialious.network.ProxyFetcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.coroutineScope
import it.micheledg.materialious.feed.Priority
import it.micheledg.materialious.feed.Profiles
import it.micheledg.materialious.app.data.ProfileScope
import it.micheledg.materialious.data.SearchType
import it.micheledg.materialious.app.link.YouTubeLink
import it.micheledg.materialious.app.profiles.PinResult
import it.micheledg.materialious.channel.ChannelActions
import it.micheledg.materialious.channel.ChannelRoute
import it.micheledg.materialious.history.HistoryRoute
import it.micheledg.materialious.playlists.PlaylistsRoute
import it.micheledg.materialious.search.SearchActions
import it.micheledg.materialious.search.SearchRoute
import it.micheledg.materialious.data.VideoRef
import it.micheledg.materialious.app.data.CastRemote
import it.micheledg.materialious.app.data.RemoteLink
import it.micheledg.materialious.network.CastMedia
import it.micheledg.materialious.network.LinkKind
import it.micheledg.materialious.network.RemoteCommand
import it.micheledg.materialious.network.RemoteQueueItem
import it.micheledg.materialious.network.SyncedSettings
import it.micheledg.materialious.playlists.AddToPlaylistSheet
import it.micheledg.materialious.playlists.PlaylistActions
import it.micheledg.materialious.playlists.PlaylistRoute
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBar
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import it.micheledg.materialious.player.ui.PlayerPosition
import it.micheledg.materialious.player.ui.SheetDock
import it.micheledg.materialious.player.ui.rememberPlayerSheetState
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.ui.input.nestedscroll.nestedScroll
import it.micheledg.materialious.settings.SettingsState
import it.micheledg.materialious.settings.StartTab
import it.micheledg.materialious.settings.ThemeMode
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable

@Serializable
data class TabKey(val tab: Tab) : NavKey

@Serializable
data class ChannelKey(val channelId: String) : NavKey

@Serializable
data class PlaylistKey(val playlistId: String) : NavKey

@Serializable
data object SettingsKey : NavKey

@Serializable
data class SearchKey(val query: String = "", val channelsOnly: Boolean = false) : NavKey

@Serializable
data object HistoryKey : NavKey

@Serializable
data object PlaylistsKey : NavKey

@Composable
fun AppRoot(
    container: AppContainer,
    controller: AppController,
    /** What lies over every screen, in the app's theme. */
    overlay: @Composable () -> Unit = {},
) {
    val screen by controller.screen.collectAsState()
    val scope by container.scope.collectAsState()
    val look by (scope?.settingsState ?: kotlinx.coroutines.flow.flowOf(SettingsState())).collectAsState(SettingsState())
    val registry by container.registry.state.collectAsState()
    if (scope != null) StartingWindowTheme(look.themeMode)
    MaterialiousTheme(dark = when (look.themeMode) { ThemeMode.System -> null; ThemeMode.Light -> false; ThemeMode.Dark -> true }, dynamic = look.dynamicColor) {
        val inPictureInPicture = it.micheledg.materialious.player.ui.rememberPictureInPictureMode(androidx.activity.compose.LocalActivity.current)
        CompositionLocalProvider(it.micheledg.materialious.ui.LocalPictureInPicture provides inPictureInPicture) {
            // A PIN prompt or Add profile opened from a running session lies over it: cancelling shows the same page and video.
            val covered = (screen is Screen.Pin || screen is Screen.Add) && controller.covering && scope != null
            if (covered) {
                val context = LocalContext.current
                val session = scope
                DisposableEffect(session) {
                    val playback = it.micheledg.materialious.player.PlaybackController.get(context)
                    playback.cover(true)
                    onDispose { playback.cover(false, resume = container.scope.value === session) }
                }
            }
            if (screen == Screen.Main || covered) scope?.let { Covered(covered) { MainHost(it, container, controller, covered) } }
            when (val s = screen) {
                Screen.Picker -> ProfilePickerScreen(registry.profiles, onPick = { controller.choose(it.id) }, onAdd = controller::startAdd)
                is Screen.Pin -> {
                    val profile = registry.profiles.firstOrNull { it.id == s.profileId }
                    if (profile == null) controller.cancel() else {
                        var message by remember(s) { mutableStateOf<String?>(null) }
                        BackHandler(enabled = controller.covering, onBack = controller::cancelPin)
                        PinHost(profile = profile, onSubmit = { pin ->
                            when (val r = controller.submitPin(profile.id, pin)) {
                                PinResult.Ok -> Unit
                                is PinResult.Wrong -> message = "wrong:${r.attemptsLeftBeforeWait}"
                                is PinResult.Locked -> message = "locked:${((r.untilMillis - System.currentTimeMillis()) / 1000).coerceAtLeast(1)}"
                            }
                        }, rawMessage = message, onCancel = controller::cancelPin)
                    }
                }
                is Screen.Add -> AddProfileHost(container, controller, first = s.first)
                Screen.Main -> Unit
            }
            overlay()
        }
    }
}

@Composable
private fun PinHost(profile: it.micheledg.materialious.app.profiles.Profile, onSubmit: (String) -> Unit, rawMessage: String?, onCancel: () -> Unit) {
    val message = rawMessage?.let {
        val n = it.substringAfter(':').toLong().toInt()
        if (it.startsWith("wrong")) androidx.compose.ui.res.pluralStringResource(R.plurals.pin_wrong, n, n) else stringResource(R.string.pin_locked, n)
    }
    PinScreen(profile, message, onSubmit, onCancel)
}

@Composable
private fun AddProfileHost(container: AppContainer, controller: AppController, first: Boolean) {
    val coroutines = rememberCoroutineScope()
    val add = remember { AddProfileController(coroutines, container.registry, container.http, argon = NativeArgon2(), onStep = { android.util.Log.i("MatSignIn", it) }, onProblem = { what, e -> android.util.Log.w("MatSignIn", "$what: ${e.javaClass.simpleName}: ${e.message?.take(120)}") }) }
    val context = LocalContext.current
    val state by add.state.collectAsState()
    DisposableEffect(Unit) { onDispose { add.stop() } }
    // Nobody looks at a code while the app is in the background: none is made then, and one is made when it comes back.
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, add) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_START) add.visible(true)
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) add.visible(false)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    // A scanned code of a signed-in device is taken here: this device signs in with what that device sends. A code of a
    // screen waiting for a sign-in has nothing to give it yet: the sign-in screen opens and the link waits for the sign-in.
    val link by controller.qrLink.collectAsState()
    LaunchedEffect(link) {
        val l = link ?: return@LaunchedEffect
        if (l.target.kind == LinkKind.SignIn && state is AddState.Server && (state as AddState.Server).busy.not()) {
            if (add.join(l.origin, l.target.code)) controller.qrLinkHandled()
        }
    }
    LaunchedEffect(state) { (state as? AddState.Added)?.let { controller.added(it.profile.id) } }
    BackHandler(enabled = !first || state !is AddState.Server) {
        if (state !is AddState.Server) add.back() else controller.cancel()
    }
    // Going back and forth between the address and the sign-in keeps what was typed in each.
    val typed = rememberSaveableStateHolder()
    when (val s = state) {
        is AddState.Server -> typed.SaveableStateProvider("server") {
            AddServerScreen(s.busy, s.problem, first, onConnect = add::connect, onCancel = controller::cancel)
        }
        is AddState.Code, is AddState.Password -> typed.SaveableStateProvider("sign-in") {
            SignInScreen(
                s, onMethod = add::select, onBack = add::back,
                onShare = { shareCode(context, it) }, onSignIn = add::signIn, onTwoFactor = add::submitTwoFactor,
            )
        }
        is AddState.Joining -> JoiningScreen(s.server, onBack = add::back)
        is AddState.Added -> Unit
    }
}

@Composable
private fun MainHost(scope: ProfileScope, container: AppContainer, controller: AppController, covered: Boolean) {
    key(scope.profile.id) {
        // The tab the profile opens on is read once, before the first screen is built; the small file is read
        // right here so no empty frame shows before the first tab.
        val startTab = remember(scope) {
            when (kotlinx.coroutines.runBlocking { scope.localPrefs.values.first().startTab }) {
                StartTab.Home -> Tab.Home
                StartTab.Channels -> Tab.Subscriptions
                StartTab.You -> Tab.You
            }
        }
        // The watch page and the save sheet are no destinations with a store of their own: in the activity's, their models
        // would go on writing to the profile they were made for after a switch.
        val models = remember(scope) { object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() } }
        DisposableEffect(models) { onDispose { models.viewModelStore.clear() } }
        CompositionLocalProvider(LocalViewModelStoreOwner provides models) { MainContent(scope, container, controller, startTab, covered) }
    }
}

@Composable
private fun MainContent(scope: ProfileScope, container: AppContainer, controller: AppController, start: Tab, covered: Boolean) {
    run {
        val registry by container.registry.state.collectAsState()
        // Null until the stored settings are read: what must not run on the defaults waits for it.
        val storedSettings by scope.settings.collectAsState(null as SyncedSettings?)
        val settings = storedSettings ?: SyncedSettings()
        val feed by scope.feed.state.collectAsState()
        // The live profile record: a PIN set from the You tab shows at once.
        val profile = registry.profiles.firstOrNull { it.id == scope.profile.id } ?: scope.profile
        // The last Home is shown at once, from disk; the network replaces it when it answers.
        var cachedHome by remember(scope) { mutableStateOf<it.micheledg.materialious.app.data.CachedHome?>(null) }
        LaunchedEffect(scope) {
            scope.homeCache?.read()?.let { cachedHome = it; scope.feed.restore(it.feed) }
            scope.refreshSettings()
            scope.feed.refresh()
        }
        // Hoisted so the feed keeps its place across tab switches and a visit to a video.
        val gridSaver = androidx.compose.foundation.lazy.grid.LazyGridState.Saver
        val feedGrid = androidx.compose.runtime.saveable.rememberSaveable(saver = gridSaver) { androidx.compose.foundation.lazy.grid.LazyGridState() }
        val subsGrid = androidx.compose.runtime.saveable.rememberSaveable(saver = gridSaver) { androidx.compose.foundation.lazy.grid.LazyGridState() }
        var reselect by remember { mutableStateOf(0) }
        val backStack = rememberNavBackStack(TabKey(start))
        val top = backStack.lastOrNull()
        val currentTab = (top as? TabKey)?.tab
        fun selectTab(tab: Tab) {
            // The tab already open: back to its top (the stack above a tab, if any, is left by back).
            if (backStack.size == 1 && currentTab == tab) { reselect++; return }
            backStack.clear()
            backStack.add(TabKey(tab))
        }
        val services = remember(scope, settings) { scope.dataServices(settings) }
        // Home asks for its recommendations on the side: the subscriptions are on screen before they arrive.
        val feedEngine = scope.feedEngine
        val homeSources = remember(services, scope) { HomeSources(scope.youtube, services.invidious) }
        val recommender = remember(services, feedEngine, homeSources) {
            HomeRecommender(
                // Two pages: the seeds go back further.
                history = { services.history.recent(pages = 2) },
                related = homeSources::related,
                // The channels the Takeout import found that are not subscribed to, once the profile is loaded; every round's worth.
                takeoutChannels = {
                    feedEngine.ready.first { it }
                    val subscribed = services.subscriptions.list().mapTo(HashSet()) { it.authorId }
                    Home.pickTakeoutChannels(feedEngine.profile.value, subscribed, System.currentTimeMillis(), count = Home.TAKEOUT_CHANNELS * 6)
                },
                channelLatest = homeSources::channelLatest,
                // The Shorts shelf: the first few subscriptions' Shorts tabs, as on the TV.
                shortLists = {
                    if (services.settings.hideShorts) emptyList() else coroutineScope { services.subscriptions.list().take(Home.SHORTS_CHANNELS).map { c -> async { runCatching { homeSources.channelShorts(c.authorId) }.getOrDefault(emptyList()) } }.awaitAll() }
                },
                search = homeSources::search,
                profile = { feedEngine.profile.value },
            )
        }
        var homeReload by remember(recommender) { mutableStateOf(0) }
        var homeRevision by remember(recommender) { mutableStateOf(0) }
        // A profile with nothing learned yet starts from the app's own watch history, once the account's copy is in.
        LaunchedEffect(feedEngine, services) {
            feedEngine.synced.first { it }
            val entries = runCatching { services.history.recent(pages = 4) }.getOrDefault(emptyList()).mapNotNull { h ->
                val channel = h.authorId
                if (channel.isNullOrEmpty() || h.videoId.isEmpty()) null
                else it.micheledg.materialious.feed.HistoryEntry(h.videoId, h.title, channel, h.author, h.watched)
            }
            if (feedEngine.seedFromHistory(entries)) {
                recommender.invalidate()
                homeRevision++
            }
        }
        // The account's profile may arrive after the first Home load: pick the sources again once it has.
        LaunchedEffect(recommender, feedEngine) {
            feedEngine.ready.first { it }
            if (!feedEngine.synced.value) {
                feedEngine.synced.first { it }
                recommender.invalidate()
                homeRevision++
            }
        }
        var freshSignals by remember(recommender) { mutableStateOf<HomeSignals?>(null) }
        LaunchedEffect(recommender, homeReload, homeRevision) { freshSignals = recommender.load(force = homeReload > 0) }
        // Coming back to the app after ten minutes away asks for a new Home, as a pull to refresh does.
        val homeLifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
        DisposableEffect(homeLifecycle, recommender) {
            val away = HomeAway()
            val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) away.left(System.currentTimeMillis())
                if (event == androidx.lifecycle.Lifecycle.Event.ON_START && away.stale(System.currentTimeMillis())) {
                    scope.backFromAway()
                    scope.feed.refresh()
                    homeReload++
                }
            }
            homeLifecycle.addObserver(observer)
            onDispose { homeLifecycle.removeObserver(observer) }
        }
        // An answer with nothing in it (every source failed: no network) does not replace the last Home's.
        val usable = freshSignals?.takeIf { it.recommendations.isNotEmpty() || it.history.isNotEmpty() }
        val homeSignals = usable ?: cachedHome?.signals ?: freshSignals ?: HomeSignals()
        // What Home was built from goes to disk once the network has answered, for the next launch.
        LaunchedEffect(usable, feed.videos.size, feed.refreshing, feed.error) {
            val signals = usable ?: return@LaunchedEffect
            if (feed.refreshing || feed.error != null || feed.videos.isEmpty()) return@LaunchedEffect
            kotlinx.coroutines.delay(2_000)
            scope.homeCache?.write(feed.videos, signals)
        }
        LaunchedEffect(feedEngine) { feedEngine.start() }
        // Above the tabs, so a visit to another screen does not cost Home its list.
        val homeRanking = remember(scope) { it.micheledg.materialious.ui.RankedSlot<Pair<HomeChip, HomeFeed>>() }
        val homeOrder = remember(scope) { ShownOrder() }
        val feedProfile by feedEngine.profile.collectAsState()
        val feedEpoch by feedEngine.epoch.collectAsState()
        var followedFailed by remember(services) { mutableStateOf(false) }
        var followedTry by remember(services) { mutableStateOf(0) }
        val followed by produceState<List<it.micheledg.materialious.data.Subscription>?>(null, services, followedTry) {
            followedFailed = false
            try { value = services.subscriptions.list() }
            catch (e: kotlin.coroutines.cancellation.CancellationException) { throw e }
            catch (e: Exception) { followedFailed = true }
        }
        // A channel followed or left changes the feed: it is read again once the taps have settled (an undo comes right after).
        LaunchedEffect(services, recommender) {
            services.subscriptions.changes.drop(1).collectLatest {
                kotlinx.coroutines.delay(1_000)
                val first = scope.feed.state.first { !it.refreshing }.videos.isEmpty()
                scope.feed.refresh()
                followedTry++
                if (first) { recommender.invalidate(); homeRevision++ }
            }
        }
        // The engine's copy goes to the device and the account when the app is left.
        val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
        DisposableEffect(lifecycle, feedEngine) {
            val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) scope.coroutines.launch { feedEngine.flush(); feedEngine.syncNow() }
            }
            lifecycle.addObserver(observer)
            onDispose { lifecycle.removeObserver(observer) }
        }
        var saveTarget by remember(scope) { mutableStateOf<VideoRef?>(null) }
        var remoteOpen by remember(scope) { mutableStateOf(false) }
        val snackbar = remember { androidx.compose.material3.SnackbarHostState() }
        val savedText = stringResource(R.string.saved_to_watch_later)
        val alreadyText = stringResource(R.string.already_in_watch_later)
        val changeText = stringResource(R.string.change_save)
        val undoText = stringResource(R.string.undo)
        val videoHiddenText = stringResource(R.string.home_video_hidden)
        val channelHiddenText = stringResource(R.string.home_channel_hidden)
        // A message with one action that takes it back; a new one replaces the one showing.
        suspend fun undoable(message: String, action: String, onUndo: suspend () -> Unit) {
            if (snackbar.notice(message, action)) onUndo()
        }
        // A refresh that fails over a list that is already showing keeps the list and says so in a message with a retry.
        val feedFailed = feed.error?.takeIf { feed.videos.isNotEmpty() }
        val offlineText = stringResource(R.string.feed_offline_snack)
        val serverText = stringResource(R.string.feed_server_snack)
        val expiredText = stringResource(R.string.feed_expired_snack)
        val retryText = stringResource(R.string.retry)
        val signInText = stringResource(R.string.sign_in_again_action)
        LaunchedEffect(feedFailed) {
            val error = feedFailed ?: return@LaunchedEffect
            snackbar.currentSnackbarData?.dismiss()
            val expired = error == FeedError.Unauthorized
            val result = snackbar.showSnackbar(
                when (error) { FeedError.Unauthorized -> expiredText; FeedError.Server -> serverText; else -> offlineText },
                if (expired) signInText else retryText, duration = androidx.compose.material3.SnackbarDuration.Indefinite,
            )
            if (result == androidx.compose.material3.SnackbarResult.ActionPerformed) { if (expired) controller.startAdd() else scope.feed.refresh() }
        }
        var offer by remember(scope) { mutableStateOf<RemoteOffer?>(null) }
        val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
        val cast = remember(scope, services) { CastRemote(appContext, scope.coroutines, CastMedia(scope.backend)) { services.instance } }
        DisposableEffect(cast) { onDispose { cast.close() } }
        fun itemOf(ref: VideoRef) = RemoteQueueItem(ref.videoId, ref.title, ref.author, ref.lengthSeconds.toDouble())
        // What plays, outside the composition. The player is not a destination of the back stack: it is one surface over all
        // of them, so it can follow a finger between page and bar.
        val playbackPosition = remember(scope) { it.micheledg.materialious.ui.PlaybackPosition() }
        val latestServices by rememberUpdatedState(services)
        val latestSettings by rememberUpdatedState(settings)
        val playing = remember(scope) {
            NowPlaying(
                ControllerPort(it.micheledg.materialious.player.PlaybackController.get(appContext)),
                scope.userQueue,
                kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate),
                readQueue = { loadQueueOf(latestServices, it) },
                related = { id -> suggestionsAfter(id, latestServices.relatedTo(latestServices.invidious.video(id))).firstOrNull()?.let { QueueEntry(it.videoId, it.title, it.author) } },
                savedPosition = { id ->
                    val ms = latestServices.history.of(listOf(id)).firstOrNull()?.let { resumeMillis(it.progress, it.lengthSeconds) } ?: 0L
                    it.micheledg.materialious.player.PlaybackController.get(appContext).startup.mark("history-ready")
                    ms
                },
                details = { id ->
                    val d = latestServices.invidious.video(id)
                    VideoRef(d.videoId, d.title, d.author, d.authorId, it.micheledg.materialious.data.Thumbs.best(d.videoThumbnails, latestServices.instance).orEmpty(), d.lengthSeconds, d.viewCount)
                },
                keepsPositions = { latestSettings.savePlaybackPosition },
                movedElsewhere = { id, since ->
                    latestServices.history.of(listOf(id)).firstOrNull()?.takeIf { it.watched > since }?.let { resumeMillis(it.progress, it.lengthSeconds) } ?: 0L
                },
                newRecorder = { _, gate ->
                    ProgressRecorder(scope.writes, latestServices.history, saveProgress = latestSettings.savePlaybackPosition, position = playbackPosition, gate = gate) { ref, watched, duration ->
                        scope.feedEngine.recordWatch(ref.authorId, ref.title, watched, duration)
                    }
                },
            )
        }
        // A switch of profile closes the scope before this screen goes: the watching ends first, so that it is saved.
        DisposableEffect(playing) {
            val remove = scope.onClosing(playing::dispose)
            onDispose { remove(); playing.dispose(); it.micheledg.materialious.player.PlaybackController.get(appContext).profileLeft() }
        }
        // A video for a TV goes at once to the one in use (the app's own or a Cast device); with none, the picker opens holding it.
        val phone = remember(appContext) { it.micheledg.materialious.player.PlaybackController.get(appContext) }
        fun fill(offered: RemoteOffer): RemoteOffer {
            // The open video's words from its page, which has them before the player does.
            val page = playing.openDetails?.takeIf { it.videoId == offered.item.videoId }
            val words = offered.copy(item = offered.item.copy(title = offered.item.title ?: page?.title, author = offered.item.author ?: page?.author))
            return fromPhone(words, phone.state.value, phone.player.currentPosition, phone.player.playbackState == androidx.media3.common.Player.STATE_ENDED)
        }
        val coroutines = rememberCoroutineScope()
        // Told from the remote's own thread once the TV has the video; the player is main thread only.
        fun pausePhone() { coroutines.launch { phone.pause() } }
        fun toTv(item: RemoteQueueItem, queueOnly: Boolean, startSeconds: Double? = null) {
            val relay = scope.remote.ui.value
            val casting = cast.ui.value.connected != null
            val wanted = RemoteOffer(item, queueOnly, startSeconds)
            val now = fill(wanted)
            when {
                casting -> cast.play(now.item, now.startSeconds, queueOnly)
                relay.selected != null && relay.link == RemoteLink.Live ->
                    if (queueOnly) scope.remote.send(RemoteCommand.QueueAdd(now.item))
                    else scope.remote.send(RemoteCommand.Load(now.item.videoId, now.startSeconds), ::pausePhone)
                // Filled again when it is sent: the phone goes on playing while the TV is picked.
                // The second is the one already filled: the phone may be on another video by then.
                else -> offer = wanted.copy(startSeconds = now.startSeconds)
            }
            remoteOpen = true
        }
        // A new state for every video that is opened from nothing, so it starts as the page and not where the last one was left.
        val sheet = rememberPlayerSheetState(
            initial = if (playing.target?.minimised == true) it.micheledg.materialious.player.ui.PlayerPosition.Minimized else it.micheledg.materialious.player.ui.PlayerPosition.Expanded,
            reset = playing.target == null,
        )
        fun minimizePlayer() { if (playing.target != null) coroutines.launch { sheet.minimize() } }
        // A video the viewer asked for; what follows by itself goes through [NowPlaying] and leaves the sheet where it is.
        fun openVideo(id: String, startSeconds: Int = 0, keepQueue: Boolean = false) {
            val up = playing.target != null
            playing.open(id, startSeconds, keepQueue)
            // Already up (as the bar, or another video): it opens to the page; from nothing it starts there.
            if (up) coroutines.launch { sheet.expand() }
        }
        // The Shorts viewer, up over everything when a Short is picked from a list; a video opened meanwhile takes its place.
        var shortsOpen by remember(scope) { mutableStateOf<Pair<ShortsList, String>?>(null) }
        val watching = playing.target != null
        LaunchedEffect(watching) { if (watching) shortsOpen = null }
        // Shorts has its own player, so none of the page or the bar is up while it is; and it is gone when the setting hides it.
        LaunchedEffect(currentTab) { if (currentTab == Tab.Shorts) playing.close() }
        LaunchedEffect(settings.hideShorts, currentTab) { if (settings.hideShorts && currentTab == Tab.Shorts) selectTab(Tab.Home) }
        val localValues by scope.localPrefs.values.collectAsState(it.micheledg.materialious.app.data.LocalValues())
        val shortsWatch = remember(scope) {
            ShortsWatch { ProgressRecorder(scope.writes, latestServices.history, saveProgress = latestSettings.savePlaybackPosition) }
        }
        LaunchedEffect(shortsWatch, shortsOpen == null, currentTab == Tab.Shorts) { shortsWatch.newSession() }
        val shortsEnvironment = remember(scope, settings, localValues) { playerEnvironment(scope, settings, null, shortsWatch::onProgress, localValues) }
        val moreText = stringResource(R.string.home_shown_more)
        val lessText = stringResource(R.string.home_shown_less)
        // Show more or less from a channel: a message that takes it back to the priority it had.
        fun steer(ref: VideoRef, priority: Priority) {
            if (ref.authorId.isBlank()) return
            val before = Profiles.priorityOf(feedProfile, ref.authorId)
            feedEngine.setPriority(ref.authorId, priority)
            coroutines.launch {
                undoable(String.format(if (priority == Priority.More) moreText else lessText, ref.author), undoText) { feedEngine.setPriority(ref.authorId, before) }
            }
        }
        val saveFailedText = stringResource(it.micheledg.materialious.playlists.R.string.save_failed)
        fun sayNotSaved() { coroutines.launch { snackbar.notice(saveFailedText) } }
        val liked = remember(services, feedEngine) {
            LikesController(coroutines, services.playlists, onLiked = { feedEngine.recordLike(it.authorId, it.title) }, onFailed = ::sayNotSaved)
        }
        LaunchedEffect(liked) { liked.follow() }
        val likes = remember(liked) {
            if (services.playlists.providers.isEmpty()) null else it.micheledg.materialious.ui.VideoLikes(liked.ids, liked::toggle)
        }
        // The hand-made queue: with nothing playing a video just starts; otherwise it is queued and a message offers the queue.
        val userQueue = scope.userQueue
        var queueRequest by remember(scope) { mutableStateOf(0) }
        val queuedText = stringResource(R.string.added_to_queue)
        val playNextText = stringResource(R.string.added_play_next)
        val viewText = stringResource(R.string.view)
        val queueing = it.micheledg.materialious.ui.VideoQueueing(
            playNext = { ref -> queueUp(ref, first = true, playNextText, viewText, userQueue, snackbar, coroutines, playing.target != null, { openVideo(it) }, { coroutines.launch { sheet.expand() }; queueRequest++ }) },
            add = { ref -> queueUp(ref, first = false, queuedText, viewText, userQueue, snackbar, coroutines, playing.target != null, { openVideo(it) }, { coroutines.launch { sheet.expand() }; queueRequest++ }) },
        )
        val listFailedText = stringResource(R.string.list_failed)
        val listLoadingText = stringResource(R.string.list_loading)
        // Liked videos and Watch later are looked up (and made) on the server first, which can fail.
        // A second tap while the id is being read would open the list twice.
        var openingList by remember(scope) { mutableStateOf(false) }
        fun openOwnList(id: suspend () -> String?) {
            if (openingList) return
            openingList = true
            coroutines.launch {
                val read = try { runCatching { id() } } finally { openingList = false }
                read.fold({ found -> found?.let { backStack.add(PlaylistKey(it)) } }, { snackbar.notice(listFailedText) })
            }
        }
        // Play all and Shuffle read the whole list before the player can open: say so, and ignore a second tap meanwhile.
        var readingList by remember(scope) { mutableStateOf(false) }
        fun playWhole(queueId: String, shuffle: Boolean, read: suspend () -> QueueData?) {
            if (readingList) return
            readingList = true
            // On the main thread: opening drives the player.
            coroutines.launch {
                val note = launch {
                    snackbar.currentSnackbarData?.dismiss()
                    snackbar.showSnackbar(listLoadingText, duration = androidx.compose.material3.SnackbarDuration.Indefinite)
                }
                val all = try { read() } finally { readingList = false; note.cancel() }
                if (all == null) snackbar.notice(listFailedText)
                else playAll(queueId, all.videos.map { it.videoId }, shuffle)?.let { start -> openVideo(start.first); playing.queue = start.queue }
            }
        }
        val actions = ShellActions(
            queueing = queueing,
            likes = likes,
            onOpenLiked = { openOwnList { services.playlists.likedId(fresh = false) } },
            onRefresh = { scope.feed.refresh(); homeReload++ },
            onLoadMore = { scope.feed.loadMore() },
            onRetryFeed = { scope.feed.retry() },
            onLoadMoreHome = { coroutines.launch { if (recommender.more()) homeRevision++ } },
            onShortShown = shortsWatch::shown,
            onOpenShorts = { list, id -> playing.close(); shortsOpen = list to id },
            // A related video replaces the one playing, so one player is ever up.
            onOpenVideo = { id -> openVideo(id) },
            onOpenChannel = { minimizePlayer(); backStack.add(ChannelKey(it)) },
            onOpenPlaylist = { minimizePlayer(); backStack.add(PlaylistKey(it)) },
            onOpenSettings = { if (backStack.lastOrNull() !is SettingsKey) backStack.add(SettingsKey) },
            onOpenSearch = { if (backStack.lastOrNull() !is SearchKey) backStack.add(SearchKey()) },
            onOpenHistory = { backStack.add(HistoryKey) },
            onOpenPlaylists = { backStack.add(PlaylistsKey) },
            onOpenWatchLater = { openOwnList { services.playlists.watchLaterId(fresh = false) } },
            onOpenRemote = { remoteOpen = true },
            onPlayOnTv = { toTv(itemOf(it), queueOnly = false) },
            onAddToTvQueue = { toTv(itemOf(it), queueOnly = true) },
            onAddToPlaylist = if (services.playlists.providers.isNotEmpty()) ({ saveTarget = it }) else null,
            // One tap, no sheet: a toast says it is done and offers the sheet to pick another list.
            onSaveToWatchLater = if (services.playlists.providers.isNotEmpty()) ({ ref ->
                coroutines.launch {
                    val saved = runCatching { services.playlists.saveToWatchLater(ref) }.getOrNull()
                    if (saved != null) {
                        if (snackbar.notice(if (saved == it.micheledg.materialious.data.WatchLaterSave.Added) savedText else alreadyText, changeText)) saveTarget = ref
                    } else sayNotSaved()
                }
            }) else null,
            onNotInterested = { ref ->
                coroutines.launch {
                    val undo = feedEngine.notInterested(ref.videoId, ref.authorId, ref.title)
                    undoable(videoHiddenText, undoText) { undo() }
                }
            },
            onDontRecommendChannel = { ref ->
                if (ref.authorId.isNotBlank()) coroutines.launch {
                    val undo = feedEngine.dontRecommend(ref.authorId)
                    undoable(String.format(channelHiddenText, ref.author), undoText) { undo() }
                }
            },
            onShowMore = { ref -> steer(ref, Priority.More) },
            onShowLess = { ref -> steer(ref, Priority.Less) },
            home = HomeActions(
                ranking = homeRanking, order = homeOrder,
                profile = feedProfile, epoch = feedEpoch, channels = followed,
                channelsFailed = followedFailed, onRetryChannels = { followedTry++ },
                onImpression = { videoId, channelId -> feedEngine.recordImpression(channelId, videoId) },
                seen = { feedEngine.seenCounts() },
                onCardOpened = feedEngine::recordClick,
                onSetPriority = feedEngine::setPriority,
                onSaveGroup = { id, name, ids -> feedEngine.upsertGroup(id ?: java.util.UUID.randomUUID().toString().take(8), it.micheledg.materialious.feed.Group(name, ids)) },
                onDeleteGroup = feedEngine::deleteGroup,
                onTopic = { token -> recommender.topic(token, homeSignals.historyItems.values.map { it.title to it.author } + feed.videos.map { it.title to it.author }) },
            ),
            onAddChannel = { if (backStack.lastOrNull() !is SearchKey) backStack.add(SearchKey(channelsOnly = true)) },
            onUndoable = { message, action, onUndo -> coroutines.launch { undoable(message, action) { onUndo() } } },
            onNotSaved = ::sayNotSaved,
            writes = scope.writes,
            onSwitchProfile = { controller.choose(it.id) },
            onAddProfile = controller::startAdd,
            onSetPin = { container.registry.setPin(profile.id, it) },
            onClearPin = { container.registry.clearPin(profile.id) },
            onRemoveProfile = { controller.remove(profile.id) },
            onSelectTab = ::selectTab,
        )
        // An address opened from outside the app (a link or another app's share): shown once this profile is open.
        // A link to a Short opens the viewer at once; the Shorts of the subscriptions come after it. What cannot be read, or is no
        // Short, goes to the player, which says why.
        fun openLinkedShort(id: String) {
            playing.close()
            val loading = ShortsList.Loading to id
            shortsOpen = loading
            coroutines.launch {
                val video = withContext(Dispatchers.IO) { runCatching { services.invidious.video(id) }.getOrNull() }
                if (shortsOpen !== loading) return@launch
                val list = video?.let(::linkedShort)
                shortsOpen = list?.let { it to id }
                if (list == null) openVideo(id)
            }
        }
        // Before the link's effect, which lets the link go: a video asked for from outside is what opens.
        KeepOpenVideo(playing, sheet, ready = storedSettings != null && !covered, incoming = { controller.link.value })
        val link by controller.link.collectAsState()
        val noChannelText = stringResource(R.string.channel_not_found)
        val unreachedText = stringResource(it.micheledg.materialious.ui.R.string.error_network)
        // A video opened before the settings are read would be resumed and saved by the defaults, not the profile's.
        val settingsRead = storedSettings != null
        LaunchedEffect(link, services, covered, settingsRead) {
            val l = link?.takeUnless { covered || !settingsRead } ?: return@LaunchedEffect
            // The lookup is waited for before the link is let go of: letting go restarts this effect.
            var unreached = false
            val channel = when (l) {
                is YouTubeLink.Channel -> l.id
                is YouTubeLink.ChannelPath -> try {
                    services.invidious.resolveChannel(l.path)
                } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    unreached = true
                    null
                }
                else -> null
            }
            // A lookup that was given up (other services, a newer link) leaves everything to the one that replaced it.
            ensureActive()
            controller.linkShown(l)
            shortsOpen = null
            // An open player would cover the notice.
            if (l is YouTubeLink.ChannelPath && channel == null) {
                minimizePlayer()
                coroutines.launch {
                    if (!unreached) snackbar.notice(noChannelText)
                    else if (snackbar.notice(unreachedText, retryText)) controller.openLink(l)
                }
            }
            // Start from the feed so back leaves the app's own history in its usual place.
            if (backStack.size > 1 || currentTab != Tab.Home) selectTab(Tab.Home)
            when (l) {
                is YouTubeLink.Video -> if (l.short && !settings.hideShorts) openLinkedShort(l.id) else { openVideo(l.id, l.startSeconds); l.playlistId?.let { playing.queue = PlayQueue(it) } }
                is YouTubeLink.Playlist -> { minimizePlayer(); backStack.add(PlaylistKey(l.id)) }
                is YouTubeLink.Search -> { minimizePlayer(); backStack.add(SearchKey(l.query)) }
                else -> channel?.let { minimizePlayer(); backStack.add(ChannelKey(it)) }
            }
        }
        // A scanned code: the signed-in half asks once, then sends this device's sign-in or links the phone to the TV.
        val qr by controller.qrLink.collectAsState()
        val linkFlow = remember(scope) { QrLinkFlow(scope.account, scope.credentials.masterKey, scope.remote) }
        var linkAsk by remember(scope) { mutableStateOf<it.micheledg.materialious.network.LinkTarget?>(null) }
        var linkBusy by remember(scope) { mutableStateOf(false) }
        val linkTexts = listOf(
            R.string.link_expired, R.string.link_already_signed_in, R.string.link_send_failed, R.string.link_other_server, R.string.link_sent,
            R.string.remote_code_invalid, R.string.remote_code_limited, R.string.remote_code_network,
        ).map { stringResource(it) }
        LaunchedEffect(qr, scope, covered) {
            // With Add profile on top the code is that screen's to take.
            val received = qr?.takeUnless { covered } ?: return@LaunchedEffect
            // The check is waited for before the link is let go of: letting go restarts this effect.
            val ownServer = it.micheledg.materialious.network.QrLink.originOf(scope.profile.serverUrl) == received.origin
            val checked = if (ownServer) linkFlow.check(received.target) else null
            controller.qrLinkHandled()
            when (checked) {
                LinkCheck.Confirm -> linkAsk = received.target
                LinkCheck.Expired -> coroutines.launch { snackbar.notice(linkTexts[0]) }
                LinkCheck.AlreadySignedIn -> coroutines.launch { snackbar.notice(linkTexts[1]) }
                LinkCheck.Failed -> coroutines.launch { snackbar.notice(linkTexts[2]) }
                null -> coroutines.launch { snackbar.notice(linkTexts[3]) }
            }
        }
        linkAsk?.takeUnless { covered }?.let { target ->
            LinkConfirmDialog(
                target.kind, target.code, busy = linkBusy, onDismiss = { linkAsk = null },
                onConfirm = {
                    linkBusy = true
                    coroutines.launch {
                        val result = linkFlow.confirm(target)
                        linkBusy = false
                        linkAsk = null
                        when (result) {
                            LinkResult.Done -> if (target.kind == LinkKind.Remote) remoteOpen = true else snackbar.notice(linkTexts[4])
                            LinkResult.Expired, LinkResult.NotValid -> snackbar.notice(if (target.kind == LinkKind.Remote) linkTexts[5] else linkTexts[0])
                            LinkResult.SendFailed -> snackbar.notice(linkTexts[2])
                            LinkResult.Limited -> snackbar.notice(linkTexts[6])
                            LinkResult.Network -> snackbar.notice(linkTexts[7])
                        }
                    }
                },
            )
        }
        saveTarget?.takeUnless { covered }?.let { AddToPlaylistSheet(services, it, onDismiss = { saveTarget = null }) }
        if (remoteOpen && !covered) RemoteSheet(
            scope.remote, cast, offer ?: playing.target?.let { RemoteOffer(RemoteQueueItem(it.videoId)) }, onDismiss = { remoteOpen = false; offer = null },
            instance = services.instance, fill = ::fill, onLoadedOnTv = ::pausePhone,
        )
        val seenUploads = remember(scope) { SeenUploadsStore(scope.localPrefs.seenUploads, scope.localPrefs::markUploadsSeen) }
        LaunchedEffect(scope) { scope.localPrefs.ensureSeenBaseline(System.currentTimeMillis() / 1000) }
        val deArrow = remember(scope, settings.deArrowEnabled, settings.deArrowTitlesOnly, settings.deArrowInstance, settings.deArrowThumbnailInstance) { scope.deArrow(settings) }
        // Where the bar docks: the bottom of the area the destinations use, which the bottom navigation (or the rail) bounds.
        var dock by remember { mutableStateOf<SheetDock?>(null) }
        val navigationBar = androidx.compose.foundation.layout.WindowInsets.navigationBars.getBottom(androidx.compose.ui.platform.LocalDensity.current)
        // The subscription bell steers Home only (no notification backend): All shows the channel more often, None less.
        val channelBell = remember(feedProfile) {
            it.micheledg.materialious.ui.ChannelBell(
                of = { id -> bellOf(Profiles.priorityOf(feedProfile, id)) },
                onSet = { id, bell -> feedEngine.setPriority(id, priorityOf(bell)) },
            )
        }
        val channelOrdering = remember(scope, feedProfile) {
            ChannelOrderingStore(feedProfile) { mode -> scope.coroutines.launch { scope.setSubscriptionsOrder(mode.wire) } }
        }
        val avatarFill = remember(services, scope) {
            AvatarFill { ids -> container.avatarFill.run(scope.channelAvatars, ids) { services.invidious.channel(it) } }
        }
        // Read where an avatar is drawn, so a picture learned does not recompose all of this.
        val pictures = scope.channelAvatars.urls.collectAsState()
        val knownAvatars = remember(pictures, services.instance, settings.displayThumbnailAvatars) {
            it.micheledg.materialious.ui.KnownAvatars({ pictures.value }, services.instance, onCards = settings.displayThumbnailAvatars)
        }
        androidx.compose.runtime.CompositionLocalProvider(
            it.micheledg.materialious.ui.LocalKnownAvatars provides knownAvatars,
            LocalAvatarFill provides avatarFill,
            it.micheledg.materialious.ui.LocalDeArrow provides deArrow,
            it.micheledg.materialious.ui.LocalWatchProgress provides services.watchProgress,
            LocalSeenUploads provides seenUploads,
            LocalChannelOrdering provides channelOrdering,
            it.micheledg.materialious.ui.LocalChannelBell provides channelBell,
            it.micheledg.materialious.ui.LocalSignInAgain provides controller::startAdd,
            it.micheledg.materialious.ui.LocalPlaybackPosition provides playbackPosition,
            it.micheledg.materialious.ui.LocalRankingDispatcher provides kotlinx.coroutines.Dispatchers.Default,
        ) {
        // The player's page is up, over the tabs and the lists; as the bar it leaves them in view.
        val pageOpen = playing.target != null && sheet.target == it.micheledg.materialious.player.ui.PlayerPosition.Expanded
        val inPip = it.micheledg.materialious.ui.LocalPictureInPicture.current
        Box(Modifier.fillMaxSize()) {
        // NavDisplay handles no back with a single entry, so a lone tab needs its own way to Home. Composed before
        // it and the player, whose handlers then come first.
        BackHandler(enabled = backStack.size == 1 && currentTab != null && currentTab != Tab.Home) { selectTab(Tab.Home) }
        TabSuite(currentTab, onSelect = ::selectTab, hideShorts = settings.hideShorts) {
            Box(
                Modifier.fillMaxSize().onGloballyPositioned { c ->
                    val at = c.positionInRoot()
                    dock = SheetDock(at.x, at.x + c.size.width, at.y + c.size.height - if (currentTab == null) navigationBar else 0)
                },
            ) {
            NavDisplay(
                backStack = backStack,
                onBack = { if (backStack.size > 1) backStack.removeLastOrNull() else if (currentTab != Tab.Home) selectTab(Tab.Home) },
                entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator(), rememberViewModelStoreNavEntryDecorator()),
                entryProvider = entryProvider {
                    entry<TabKey> { key ->
                        TabScreen(
                            key.tab, profile, registry.profiles, settings, feed, actions, services = services, home = homeSignals,
                            feedGrid = feedGrid, subsGrid = subsGrid, reselect = reselect,
                            shortsPlayer = { id, m -> it.micheledg.materialious.player.ui.ShortPlayer(shortsEnvironment, id, m) },
                        )
                    }
                    entry<SettingsKey> {
                        SettingsHost(scope, container, controller, profile, registry.profiles, onBack = { backStack.removeLastOrNull() })
                    }
                    entry<SearchKey> { key ->
                        Scaffold { padding ->
                            SearchRoute(services, SearchActions(actions.video, actions.onOpenPlaylist), Modifier.padding(padding), initialQuery = key.query, initialType = if (key.channelsOnly) SearchType.Channel else SearchType.All, onBack = { backStack.removeLastOrNull() })
                        }
                    }
                    entry<HistoryKey> {
                        DetailScaffold(onBack = { backStack.removeLastOrNull() }, title = stringResource(R.string.tab_history)) { padding ->
                            HistoryRoute(services, actions.video, Modifier.padding(padding), onFailed = ::sayNotSaved)
                        }
                    }
                    entry<PlaylistsKey> {
                        DetailScaffold(onBack = { backStack.removeLastOrNull() }, title = stringResource(R.string.tab_playlists)) { padding ->
                            PlaylistsRoute(services, actions.onOpenPlaylist, Modifier.padding(padding), onFailed = ::sayNotSaved)
                        }
                    }
                    entry<ChannelKey> { key ->
                        var name by rememberSaveable { mutableStateOf<String?>(null) }
                        DetailScaffold(onBack = { backStack.removeLastOrNull() }, title = name) { padding ->
                            ChannelRoute(services, key.channelId, ChannelActions(
                                actions.video, actions.onOpenPlaylist,
                                onOpenShort = { shorts, id -> actions.onOpenShorts(ShortsList.Paged(shorts), id) },
                                // The newest first is the uploads list (the id with UC turned into UU); the other sort chips read the Videos tab in that order.
                                onPlayUploads = if (uploadsPlaylistId(key.channelId) == null) null else ({ _, sort, shuffle ->
                                    channelQueueId(key.channelId, sort)?.let { list -> playWhole(list, shuffle) { loadQueueOf(services, list) } }
                                    Unit
                                }),
                                onOffline = { scope.coroutines.launch { snackbar.notice(offlineText) } },
                                onFailed = ::sayNotSaved,
                                onTitle = { name = it },
                            ), Modifier.padding(padding))
                        }
                    }
                    entry<PlaylistKey> { key ->
                        var name by rememberSaveable { mutableStateOf<String?>(null) }
                        DetailScaffold(onBack = { backStack.removeLastOrNull() }, title = name) { padding ->
                            // A video opened from a playlist page plays that playlist.
                            val v = actions.video
                            val fromList = VideoActions(
                                onOpen = { id -> openVideo(id); playing.queue = PlayQueue(key.playlistId) },
                                onOpenChannel = v.onOpenChannel, onAddToPlaylist = v.onAddToPlaylist, onShare = v.onShare, onPlayOnTv = v.onPlayOnTv, onAddToTvQueue = v.onAddToTvQueue, extras = v.extras, onSaveToWatchLater = v.onSaveToWatchLater, likes = v.likes, queueing = v.queueing,
                            )
                            PlaylistRoute(
                                services, key.playlistId,
                                PlaylistActions(
                                    fromList, onDeleted = { backStack.removeLastOrNull() },
                                    // The whole list is read first (up to five pages), so a shuffle mixes all of it.
                                    onPlay = { shuffle -> playWhole(key.playlistId, shuffle) { loadQueue(services.playlists, key.playlistId) } },
                                    onTitle = { name = it },
                                    onFailed = ::sayNotSaved,
                                ),
                                Modifier.padding(padding),
                            )
                        }
                    }
                },
            )
            if (shortsOpen == null && !pageOpen) it.micheledg.materialious.ui.NoticeHost(snackbar, Modifier.align(androidx.compose.ui.Alignment.BottomCenter), bottomInset = if (playing.target != null) androidx.compose.ui.unit.Dp(67f) else androidx.compose.ui.unit.Dp(0f))
            }
        }
        val placed = dock
        if (playing.target != null && placed != null) {
            WatchHost(
                scope, settings, services, playing, sheet, placed, actions.video, onClose = playing::close,
                onQueueOpen = { id -> openVideo(id, keepQueue = true) },
                queueRequest = queueRequest,
                onPlayOnTv = { id, seconds -> toTv(RemoteQueueItem(id), queueOnly = false, startSeconds = seconds.toDouble()) },
            )
            // The page covers the messages of what is underneath, and most of them are about the video on it.
            if (shortsOpen == null && pageOpen && !inPip) it.micheledg.materialious.ui.NoticeHost(snackbar, Modifier.align(androidx.compose.ui.Alignment.BottomCenter).navigationBarsPadding())
        }
        shortsOpen?.let { (list, id) ->
            Box(Modifier.fillMaxSize()) {
                ShortsViewer(
                    list, id, services.instance,
                    // Its channel's page may be the one underneath.
                    actions.video.withChannel { c -> shortsOpen = null; if ((backStack.lastOrNull() as? ChannelKey)?.channelId != c) actions.onOpenChannel(c) },
                    actions.likes, services, onClose = { shortsOpen = null },
                    player = { v, m -> it.micheledg.materialious.player.ui.ShortPlayer(shortsEnvironment, v, m) }, onShown = shortsWatch::shown,
                    others = remember(homeSignals.shorts, feed.videos) { homeSignals.shorts + feed.videos.filter { it.isShort }.map { it.toItem(settings.displayThumbnailAvatars) } },
                    onMoreOthers = actions.onLoadMore,
                )
                it.micheledg.materialious.ui.NoticeHost(snackbar, Modifier.align(androidx.compose.ui.Alignment.BottomCenter).navigationBarsPadding())
            }
        }
        }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailScaffold(onBack: () -> Unit, title: String? = null, content: @Composable (PaddingValues) -> Unit) {
    val barBehavior = androidx.compose.material3.TopAppBarDefaults.enterAlwaysScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(barBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                scrollBehavior = barBehavior,
                title = { if (title != null) Text(title, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back)) } },
            )
        },
        content = content,
    )
}

/** The bar on a phone, the rail on a wider window; hidden (`null`) while a full-screen destination is up. */
@Composable
fun TabSuite(current: Tab?, onSelect: (Tab) -> Unit, hideShorts: Boolean = false, content: @Composable () -> Unit) {
    val suite = NavigationSuiteScaffoldDefaults.calculateFromAdaptiveInfo(currentWindowAdaptiveInfo())
    NavigationSuiteScaffold(
        layoutType = if (current == null) NavigationSuiteType.None else suite,
        navigationSuiteItems = {
            Tab.entries.filter { !hideShorts || it != Tab.Shorts }.forEach { tab ->
                item(
                    selected = tab == current,
                    onClick = { onSelect(tab) },
                    icon = { Icon(tab.icon, contentDescription = null) },
                    label = { NavigationLabel(stringResource(tab.label), fixedWidth = suite == NavigationSuiteType.NavigationBar) },
                )
            }
        },
    ) { content() }
}

/**
 * A destination's name on one line. An item of the bar cannot widen ([fixedWidth]): its text grows with the system
 * font up to 1.3x, and shrinks where that does not fit. The rail widens, so its text follows the system font.
 */
@Composable
private fun NavigationLabel(text: String, fixedWidth: Boolean) {
    if (!fixedWidth) {
        Text(text, maxLines = 1, softWrap = false)
        return
    }
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, minOf(density.fontScale, 1.3f))) {
        val largest = LocalTextStyle.current.fontSize
        Text(
            text, maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = largest, stepSize = 0.25.sp),
        )
    }
}

/** The Android share sheet with the code as plain text. */
private fun shareCode(context: android.content.Context, code: String) {
    val send = android.content.Intent(android.content.Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(android.content.Intent.EXTRA_TEXT, code)
    context.startActivity(android.content.Intent.createChooser(send, null))
}

/** Queues [ref] by hand, or starts it when nothing is playing; says so with a message that offers the queue. */
private fun queueUp(
    ref: VideoRef, first: Boolean, message: String, viewLabel: String, queue: it.micheledg.materialious.app.data.UserQueue,
    snackbar: androidx.compose.material3.SnackbarHostState, coroutines: kotlinx.coroutines.CoroutineScope, playing: Boolean,
    start: (String) -> Unit, view: () -> Unit,
) {
    if (!playing) { start(ref.videoId); return }
    val video = it.micheledg.materialious.app.data.QueuedVideo.of(ref)
    if (first) queue.playNext(video) else queue.add(video)
    coroutines.launch {
        if (snackbar.notice(message, viewLabel)) view()
    }
}

/** The bell a channel's Home priority amounts to: More often is All, Less often (or never) is None. */
internal fun bellOf(priority: Priority) = when (priority) {
    Priority.More -> it.micheledg.materialious.ui.Bell.All
    Priority.Normal -> it.micheledg.materialious.ui.Bell.Personalized
    Priority.Less, Priority.Never -> it.micheledg.materialious.ui.Bell.None
}

internal fun priorityOf(bell: it.micheledg.materialious.ui.Bell) = when (bell) {
    it.micheledg.materialious.ui.Bell.All -> Priority.More
    it.micheledg.materialious.ui.Bell.Personalized -> Priority.Normal
    it.micheledg.materialious.ui.Bell.None -> Priority.Less
}
