package it.micheledg.materialious.app.ui

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import it.micheledg.materialious.app.CrashLog
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import it.micheledg.materialious.BuildConfig
import it.micheledg.materialious.app.AppController
import it.micheledg.materialious.app.MaterialiousApplication
import it.micheledg.materialious.settings.UpdateActions
import androidx.compose.ui.platform.LocalUriHandler
import it.micheledg.materialious.app.data.AppContainer
import it.micheledg.materialious.app.data.ProfileScope
import it.micheledg.materialious.app.profiles.Profile
import it.micheledg.materialious.settings.AboutInfo
import it.micheledg.materialious.settings.AccountActions
import it.micheledg.materialious.settings.ContentActions
import it.micheledg.materialious.settings.ProfileRow
import it.micheledg.materialious.settings.SettingsRoute
import it.micheledg.materialious.settings.SettingsState
import it.micheledg.materialious.app.data.PickedFile
import it.micheledg.materialious.app.data.TakeoutImport
import it.micheledg.materialious.feed.Group
import it.micheledg.materialious.feed.PhraseKind
import it.micheledg.materialious.feed.Profiles
import it.micheledg.materialious.settings.ChannelChoice
import it.micheledg.materialious.settings.FeedGroup
import it.micheledg.materialious.settings.HomeFeedActions
import it.micheledg.materialious.settings.HomeFeedState
import it.micheledg.materialious.settings.TakeoutResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private fun Profile.row() = ProfileRow(id, label, username, hasPin, initial)

/** The settings of the profile in use, wired to the registry (account, PIN) and to the profile's stores. */
@Composable
fun SettingsHost(
    scope: ProfileScope,
    container: AppContainer,
    controller: AppController,
    profile: Profile,
    profiles: List<Profile>,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by scope.settingsState.collectAsState(SettingsState())
    val coroutines = rememberCoroutineScope()
    var syncedKeys by remember(scope) { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(scope) { syncedKeys = scope.db.settings().all().first().filter { it.value != null }.map { it.key } }
    val density = LocalDensity.current
    val context = LocalContext.current
    val lastCrash = remember { CrashLog.last(context) }
    val about = AboutInfo(
        versionName = BuildConfig.VERSION_NAME,
        versionCode = BuildConfig.VERSION_CODE,
        debug = BuildConfig.DEBUG,
        androidRelease = Build.VERSION.RELEASE,
        sdk = Build.VERSION.SDK_INT,
        device = "${Build.MANUFACTURER} ${Build.MODEL}",
        locale = LocalConfiguration.current.locales[0].toLanguageTag(),
        fontScale = density.fontScale,
        serverHost = profile.serverUrl.substringAfter("://").substringBefore('/'),
        serverVersion = null,
        syncedKeys = syncedKeys,
        lastCrash = lastCrash,
    )
    val updates = (context.applicationContext as MaterialiousApplication).updates
    val update by updates.state.collectAsState()
    val uriHandler = LocalUriHandler.current
    val engine = scope.feedEngine
    val feed by engine.profile.collectAsState()
    val hiddenChannels = feed.prefs.hiddenChannels.count { it.value.value }
    var channels by remember(scope) { mutableStateOf<List<ChannelChoice>?>(null) }
    var channelsFailed by remember(scope) { mutableStateOf(false) }
    var channelsTry by remember(scope) { mutableStateOf(0) }
    LaunchedEffect(scope, channelsTry) {
        channelsFailed = false
        runCatching { scope.dataServices(scope.settings.first()).subscriptions.list() }.fold(
            { read -> channels = read.map { ChannelChoice(it.authorId, it.author) }.sortedBy { it.name.lowercase() } },
            { channelsFailed = true },
        )
    }
    var importing by remember { mutableStateOf(false) }
    var imported by remember { mutableStateOf<TakeoutResult?>(null) }
    var importFailed by remember { mutableStateOf(false) }
    val homeFeed = HomeFeedState(
        discovery = Profiles.discoveryOf(feed),
        follow = Profiles.activePhrases(feed, PhraseKind.Follow), block = Profiles.activePhrases(feed, PhraseKind.Block),
        groups = Profiles.activeGroups(feed).map { FeedGroup(it.id, it.name, it.channelIds) },
        channels = channels, channelsFailed = channelsFailed, importing = importing, imported = imported, importFailed = importFailed,
    )
    val homeFeedActions = HomeFeedActions(
        onDiscovery = engine::setDiscovery,
        onAddTopic = { block, phrase -> engine.setTopic(if (block) PhraseKind.Block else PhraseKind.Follow, phrase, true) },
        onRemoveTopic = { block, phrase -> engine.setTopic(if (block) PhraseKind.Block else PhraseKind.Follow, phrase, false) },
        onSaveGroup = { id, name, ids -> engine.upsertGroup(id ?: java.util.UUID.randomUUID().toString().take(8), Group(name, ids)) },
        onDeleteGroup = engine::deleteGroup,
        onImport = { uris ->
            importing = true; importFailed = false; imported = null
            coroutines.launch {
                val seed = withContext(Dispatchers.IO) {
                    runCatching {
                        TakeoutImport.read(uris.map { u -> PickedFile(displayName(context, u)) { context.contentResolver.openInputStream(u) ?: error("cannot open") } }, System.currentTimeMillis())
                    }.getOrNull()
                }
                if (seed == null) importFailed = true else imported = engine.importTakeout(seed).let { TakeoutResult(it.videos, it.channels, it.subscriptions) }
                importing = false
            }
        },
        onReset = { coroutines.launch { engine.reset(); imported = null; importFailed = false } },
        onRetryChannels = { channelsTry++ },
    )
    SettingsRoute(
        updates = UpdateActions(
            status = update.status,
            onCheck = { coroutines.launch { updates.check() } },
            onDownload = { uriHandler.openUri(update.download) },
        ),
        content = ContentActions(hiddenChannels) { engine.resetHiddenChannels() },
        homeFeed = homeFeed,
        homeFeedActions = homeFeedActions,
        state = state,
        onChange = { new -> coroutines.launch { scope.saveSettings(state, new) } },
        profile = profile.row(),
        profiles = profiles.map { it.row() },
        account = AccountActions(
            onSwitch = { controller.choose(it) },
            onAdd = controller::startAdd,
            onSignOut = { controller.remove(profile.id) },
            onSetPin = { container.registry.setPin(profile.id, it) },
            onClearPin = { container.registry.clearPin(profile.id) },
            // The account's other sessions end; this one, the one asking, stays. The count says how many devices that was.
            onSignOutOthers = { withContext(Dispatchers.IO) { runCatching { scope.account.revokeOtherSessions() }.getOrNull() } },
        ),
        about = about,
        onBack = onBack,
        avatar = { row, size -> profiles.firstOrNull { it.id == row.id }?.let { ProfileAvatar(it, size = size) } },
        modifier = modifier,
    )
}

/** The name a picked document carries, which tells a Takeout file from another. */
private fun displayName(context: android.content.Context, uri: android.net.Uri): String =
    runCatching {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment.orEmpty()
