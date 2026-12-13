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
    val hidden by scope.localPrefs.homeHidden.collectAsState(it.micheledg.materialious.app.data.HomeHidden())
    SettingsRoute(
        updates = UpdateActions(
            status = update.status,
            onCheck = { coroutines.launch { updates.check() } },
            onDownload = { uriHandler.openUri(update.download) },
        ),
        content = ContentActions(hidden.channels.size) { coroutines.launch { scope.localPrefs.resetHiddenChannels() } },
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
        ),
        about = about,
        onBack = onBack,
        avatar = { row, size -> profiles.firstOrNull { it.id == row.id }?.let { ProfileAvatar(it, size = size) } },
        modifier = modifier,
    )
}
