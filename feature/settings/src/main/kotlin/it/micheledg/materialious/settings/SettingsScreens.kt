package it.micheledg.materialious.settings

import it.micheledg.materialious.ui.OutOfPictureInPicture
import android.content.ClipData
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhonelinkErase
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.micheledg.materialious.network.SponsorBlockCategories
import it.micheledg.materialious.ui.NoticeHost
import it.micheledg.materialious.ui.notice
import it.micheledg.materialious.network.SponsorChoice
import it.micheledg.materialious.network.CaptionAction
import it.micheledg.materialious.network.CaptionRuleSpec
import it.micheledg.materialious.network.CaptionRulesDocument
import kotlinx.coroutines.launch
import java.util.Locale

enum class SettingsPage(@StringRes val label: Int, val icon: ImageVector) {
    Home(R.string.settings_title, Icons.Filled.Tune),
    Account(R.string.settings_account, Icons.Filled.Person),
    Playback(R.string.settings_playback, Icons.Filled.PlayArrow),
    Captions(R.string.settings_captions, Icons.Filled.ClosedCaption),
    Appearance(R.string.settings_appearance, Icons.Filled.Palette),
    Content(R.string.settings_content, Icons.Filled.Tune),
    HomeFeed(R.string.settings_home_feed, Icons.Filled.AutoAwesome),
    About(R.string.settings_about, Icons.Filled.Info),
}

private val MAX_WIDTH = 640.dp

/**
 * The settings of the profile in use. On a phone the list of pages leads to one page at a time; on a wide
 * window the list stays on the left. [onChange] receives the whole new state; the app writes what differs.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsRoute(
    state: SettingsState,
    onChange: (SettingsState) -> Unit,
    profile: ProfileRow,
    profiles: List<ProfileRow>,
    account: AccountActions,
    about: AboutInfo,
    onBack: () -> Unit,
    avatar: @Composable (ProfileRow, Dp) -> Unit,
    modifier: Modifier = Modifier,
    initialPage: SettingsPage = SettingsPage.Home,
    updates: UpdateActions = UpdateActions(),
    content: ContentActions = ContentActions(),
    homeFeed: HomeFeedState = HomeFeedState(),
    homeFeedActions: HomeFeedActions = HomeFeedActions(),
) {
    var page by rememberSaveable { mutableStateOf(initialPage) }
    val snackbar = remember { SnackbarHostState() }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val wide = maxWidth >= 720.dp
        val shown = if (wide && page == SettingsPage.Home) SettingsPage.Account else page
        BackHandler(enabled = !wide && page != SettingsPage.Home) { page = SettingsPage.Home }
        // The list keeps its place; each page starts at its own top.
        val listScroll = rememberScrollState()
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(if (wide) SettingsPage.Home.label else shown.label)) },
                    navigationIcon = {
                        IconButton(onClick = { if (!wide && page != SettingsPage.Home) page = SettingsPage.Home else onBack() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.settings_back))
                        }
                    },
                )
            },
            snackbarHost = { NoticeHost(snackbar) },
        ) { padding ->
            val content: @Composable () -> Unit = {
                PageContent(shown, state, onChange, profile, profiles, account, about, snackbar, avatar, updates, content, homeFeed, homeFeedActions)
            }
            if (wide) {
                Row(Modifier.padding(padding).fillMaxSize()) {
                    Column(Modifier.width(320.dp).fillMaxHeight().verticalScroll(listScroll)) {
                        PageList(selected = shown, onOpen = { page = it })
                    }
                    VerticalDivider()
                    val pageScroll = key(shown) { rememberScrollState() }
                    Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(pageScroll)) {
                        Column(Modifier.widthIn(max = MAX_WIDTH)) { content() }
                    }
                }
            } else {
                val pageScroll = key(page) { rememberScrollState() }
                Column(Modifier.padding(padding).fillMaxSize().verticalScroll(if (page == SettingsPage.Home) listScroll else pageScroll)) {
                    if (page == SettingsPage.Home) PageList(selected = null, onOpen = { page = it }) else content()
                }
            }
        }
    }
}

@Composable
private fun PageList(selected: SettingsPage?, onOpen: (SettingsPage) -> Unit) {
    SettingsPage.entries.filter { it != SettingsPage.Home }.forEach { p ->
        ListItem(
            leadingContent = { Icon(p.icon, contentDescription = null) },
            headlineContent = { Text(stringResource(p.label)) },
            colors = if (p == selected) ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.secondaryContainer) else ListItemDefaults.colors(),
            modifier = Modifier.clickable { onOpen(p) }.testTag("page-${p.name}"),
        )
    }
}

@Composable
private fun PageContent(
    page: SettingsPage,
    s: SettingsState,
    change: (SettingsState) -> Unit,
    profile: ProfileRow,
    profiles: List<ProfileRow>,
    account: AccountActions,
    about: AboutInfo,
    snackbar: SnackbarHostState,
    avatar: @Composable (ProfileRow, Dp) -> Unit,
    updates: UpdateActions,
    content: ContentActions,
    homeFeed: HomeFeedState,
    homeFeedActions: HomeFeedActions,
) {
    when (page) {
        SettingsPage.Account -> AccountPage(profile, profiles, account, avatar, snackbar)
        SettingsPage.Playback -> PlaybackPage(s, change)
        SettingsPage.Captions -> CaptionsPage(s, change)
        SettingsPage.Appearance -> AppearancePage(s, change)
        SettingsPage.Content -> ContentPage(s, change, content, snackbar)
        SettingsPage.HomeFeed -> HomeFeedPage(homeFeed, homeFeedActions)
        SettingsPage.About -> AboutPage(about, s, snackbar, updates)
        SettingsPage.Home -> Unit
    }
}

// ---- shared rows ----

@Composable
internal fun SectionHeader(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp))
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, enabled: Boolean = true, tag: String = label, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(label) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null, enabled = enabled) },
        modifier = Modifier.selectable(selected = checked, enabled = enabled, role = Role.Switch, onClick = { onChange(!checked) }).testTag("switch-$tag"),
    )
}

/** A row that shows its current value and opens a list of choices. */
@Composable
private fun <T> ChoiceRow(label: String, value: String, options: List<Pair<T, String>>, selected: T, tag: String = label, enabled: Boolean = true, onSelect: (T) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    ListItem(
        headlineContent = { Text(label) },
        // Under the label, not beside it: a long value squeezed the label into a column of broken words.
        supportingContent = { Text(value) },
        modifier = Modifier.clickable(enabled = enabled) { open = true }.testTag("choice-$tag"),
        colors = if (enabled) ListItemDefaults.colors() else ListItemDefaults.colors(headlineColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f), supportingColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)),
    )
    if (open) {
        OutOfPictureInPicture {
            AlertDialog(
                onDismissRequest = { open = false },
                title = { Text(label) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        options.forEach { (v, text) ->
                            Row(
                                Modifier.fillMaxWidth().selectable(selected = v == selected, role = Role.RadioButton, onClick = { open = false; onSelect(v) }).padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = v == selected, onClick = null)
                                Text(text, Modifier.padding(start = 12.dp))
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.settings_close)) } },
            )
        }
    }
}

// ---- account ----

@Composable
private fun AccountPage(profile: ProfileRow, profiles: List<ProfileRow>, actions: AccountActions, avatar: @Composable (ProfileRow, Dp) -> Unit, snackbar: SnackbarHostState) {
    var pinDialog by rememberSaveable { mutableStateOf(false) }
    var removePin by rememberSaveable { mutableStateOf(false) }
    var signOut by rememberSaveable { mutableStateOf(false) }
    var signOutOthers by rememberSaveable { mutableStateOf(false) }
    val coroutines = rememberCoroutineScope()
    val resources = LocalContext.current.resources
    SectionHeader(stringResource(R.string.account_profiles))
    profiles.forEach { p ->
        val current = p.id == profile.id
        ListItem(
            leadingContent = { avatar(p, 40.dp) },
            headlineContent = { Text(p.label) },
            supportingContent = { Text(p.username) },
            trailingContent = {
                when {
                    current -> Icon(Icons.Filled.Check, contentDescription = stringResource(R.string.account_current))
                    p.hasPin -> Icon(Icons.Filled.Lock, contentDescription = stringResource(R.string.account_pin))
                }
            },
            modifier = Modifier.clickable(enabled = !current) { actions.onSwitch(p.id) }.testTag("profile-${p.id}"),
        )
    }
    ListItem(
        leadingContent = { Icon(Icons.Filled.Add, contentDescription = null) },
        headlineContent = { Text(stringResource(R.string.account_add)) },
        modifier = Modifier.clickable { actions.onAdd() }.testTag("add-profile"),
    )
    HorizontalDivider()
    SectionHeader(stringResource(R.string.account_pin))
    ListItem(
        headlineContent = { Text(stringResource(if (profile.hasPin) R.string.account_pin_change else R.string.account_pin_set)) },
        modifier = Modifier.clickable { pinDialog = true }.testTag("pin-set"),
    )
    if (profile.hasPin) {
        ListItem(headlineContent = { Text(stringResource(R.string.account_pin_remove)) }, modifier = Modifier.clickable { removePin = true }.testTag("pin-remove"))
    }
    HorizontalDivider()
    ListItem(
        leadingContent = { Icon(Icons.Filled.PhonelinkErase, contentDescription = null) },
        headlineContent = { Text(stringResource(R.string.account_sign_out_others)) },
        modifier = Modifier.clickable { signOutOthers = true }.testTag("sign-out-others"),
    )
    ListItem(
        leadingContent = { Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
        headlineContent = { Text(stringResource(R.string.account_sign_out), color = MaterialTheme.colorScheme.error) },
        modifier = Modifier.clickable { signOut = true }.testTag("sign-out"),
    )
    if (pinDialog) PinDialog(onDismiss = { pinDialog = false }, onSave = { pinDialog = false; actions.onSetPin(it) })
    if (removePin) {
        OutOfPictureInPicture {
            AlertDialog(
                onDismissRequest = { removePin = false },
                title = { Text(stringResource(R.string.account_pin_remove)) },
                confirmButton = { TextButton(onClick = { removePin = false; actions.onClearPin() }) { Text(stringResource(R.string.settings_remove)) } },
                dismissButton = { TextButton(onClick = { removePin = false }) { Text(stringResource(R.string.settings_cancel)) } },
            )
        }
    }
    if (signOutOthers) {
        SignOutOthersDialog(
            onDismiss = { signOutOthers = false },
            onConfirm = {
                signOutOthers = false
                coroutines.launch {
                    val ended = actions.onSignOutOthers()
                    snackbar.notice(
                        if (ended == null) resources.getString(R.string.account_sign_out_others_failed)
                        else if (ended == 0) resources.getString(R.string.account_sign_out_others_none)
                        else resources.getQuantityString(R.plurals.account_sign_out_others_done, ended, ended),
                    )
                }
            },
        )
    }
    if (signOut) {
        OutOfPictureInPicture {
            AlertDialog(
                onDismissRequest = { signOut = false },
                title = { Text(profile.label) },
                text = { Text(stringResource(R.string.account_sign_out_confirm)) },
                confirmButton = {
                    TextButton(onClick = { signOut = false; actions.onSignOut() }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                        Text(stringResource(R.string.account_sign_out))
                    }
                },
                dismissButton = { TextButton(onClick = { signOut = false }) { Text(stringResource(R.string.settings_cancel)) } },
            )
        }
    }
}

/** Asks once; the one thing it means is that every other device has to sign in again. */
@Composable
internal fun SignOutOthersDialog(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    OutOfPictureInPicture {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.account_sign_out_others_title)) },
            text = { Text(stringResource(R.string.account_sign_out_others_body)) },
            confirmButton = { TextButton(onClick = onConfirm, modifier = Modifier.testTag("sign-out-others-confirm")) { Text(stringResource(R.string.account_sign_out_others)) } },
            dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.settings_cancel)) } },
        )
    }
}

/** True for exactly four digits. */
fun isValidPin(pin: String) = pin.length == 4 && pin.all { it in '0'..'9' }

@Composable
fun PinDialog(onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var pin by rememberSaveable { mutableStateOf("") }
    PinDialogContent(pin, onPin = { v -> if (v.length <= 4 && v.all { it.isDigit() }) pin = v }, onDismiss = onDismiss, onSave = onSave)
}

@Composable
internal fun PinDialogContent(pin: String, onPin: (String) -> Unit, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    OutOfPictureInPicture {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.account_pin)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = pin,
                        onValueChange = onPin,
                        label = { Text(stringResource(R.string.account_pin)) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.testTag("pin-field"),
                    )
                    Text(stringResource(R.string.account_pin_device_only), style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = { onSave(pin) }, enabled = isValidPin(pin), modifier = Modifier.testTag("pin-save")) { Text(stringResource(R.string.settings_save)) } },
            dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.settings_cancel)) } },
        )
    }
}

// ---- playback ----

@Composable
private fun PlaybackPage(s: SettingsState, change: (SettingsState) -> Unit) {
    val auto = stringResource(R.string.playback_quality_auto)
    val qualities = QUALITY_CHOICES.map { it to (it?.let { h -> stringResource(R.string.playback_quality_height, h) } ?: auto) }
    ChoiceRow(stringResource(R.string.playback_quality), qualities.first { it.first == s.quality }.second, qualities, s.quality, tag = "quality") { change(s.copy(quality = it)) }
    SwitchRow(stringResource(R.string.playback_autoplay_next), s.autoplayNext, tag = "autoplay") { change(s.copy(autoplayNext = it)) }
    val speeds = SPEED_CHOICES.map { it to stringResource(R.string.playback_speed_value, speedText(it)) }
    ChoiceRow(stringResource(R.string.playback_speed), stringResource(R.string.playback_speed_value, speedText(s.speed)), speeds, s.speed, tag = "speed") { change(s.copy(speed = it)) }
    SwitchRow(stringResource(R.string.playback_resume), s.resume, tag = "resume") { change(s.copy(resume = it)) }
    SectionHeader(stringResource(R.string.settings_this_device))
    SwitchRow(stringResource(R.string.playback_background), s.backgroundPlay, tag = "background") { change(s.copy(backgroundPlay = it)) }
    SwitchRow(stringResource(R.string.playback_pip), s.pictureInPicture, tag = "pip") { change(s.copy(pictureInPicture = it)) }
}

fun speedText(speed: Float): String = if (speed == speed.toInt().toFloat()) speed.toInt().toString() else speed.toString().trimEnd('0')

// ---- captions ----

private val COMMON_LANGUAGES = listOf("ar", "bn", "cs", "de", "el", "en", "es", "fa", "fr", "he", "hi", "hu", "id", "it", "ja", "ko", "nl", "pl", "pt", "ro", "ru", "sv", "th", "tr", "uk", "vi", "zh")

fun languageName(code: String): String =
    if (code == "*") "" else Locale.forLanguageTag(code).getDisplayLanguage(Locale.getDefault()).ifBlank { code }.replaceFirstChar { it.uppercase() }

@Composable
private fun CaptionsPage(s: SettingsState, change: (SettingsState) -> Unit) {
    var editing by rememberSaveable { mutableStateOf<Int?>(null) }
    val rules = s.captionRules
    SectionHeader(stringResource(R.string.captions_rules))
    rules.forEachIndexed { i, r ->
        ListItem(headlineContent = { Text(ruleText(r)) }, modifier = Modifier.clickable { editing = i }.testTag("rule-$i"))
    }
    ListItem(
        leadingContent = { Icon(Icons.Filled.Add, contentDescription = null) },
        headlineContent = { Text(stringResource(R.string.captions_rule_add)) },
        modifier = Modifier.clickable { editing = rules.size }.testTag("rule-add"),
    )
    HorizontalDivider()
    val sizes = listOf(CaptionSize.Small to R.string.captions_size_small, CaptionSize.Medium to R.string.captions_size_medium, CaptionSize.Large to R.string.captions_size_large, CaptionSize.ExtraLarge to R.string.captions_size_xl)
        .map { (v, res) -> v to stringResource(res) }
    ChoiceRow(stringResource(R.string.captions_size), sizes.first { it.first == s.captionSize }.second, sizes, s.captionSize, tag = "caption-size") { change(s.copy(captionSize = it)) }
    val backgrounds = listOf(CaptionBackground.None to R.string.captions_background_none, CaptionBackground.Light to R.string.captions_background_light, CaptionBackground.Medium to R.string.captions_background_medium, CaptionBackground.Solid to R.string.captions_background_solid)
        .map { (v, res) -> v to stringResource(res) }
    ChoiceRow(stringResource(R.string.captions_background), backgrounds.first { it.first == s.captionBackground }.second, backgrounds, s.captionBackground, tag = "caption-bg") { change(s.copy(captionBackground = it)) }
    CaptionSample(s.captionSize, s.captionBackground)
    editing?.let { index ->
        RuleDialog(
            initial = rules.getOrNull(index) ?: CaptionRuleSpec("*", CaptionAction.Uploaded, "en"),
            isNew = index >= rules.size,
            canMoveUp = index in 1 until rules.size,
            canMoveDown = index in 0 until rules.size - 1,
            onDismiss = { editing = null },
            onSave = { r ->
                editing = null
                change(s.copy(captionRules = if (index >= rules.size) (rules + r).take(CaptionRulesDocument.MAX_RULES) else rules.mapIndexed { k, old -> if (k == index) r else old }))
            },
            onDelete = { editing = null; change(s.copy(captionRules = rules.filterIndexed { k, _ -> k != index })) },
            onMove = { delta ->
                editing = null
                change(s.copy(captionRules = rules.toMutableList().also { it.add(index + delta, it.removeAt(index)) }))
            },
        )
    }
}

@Composable
private fun ruleText(r: CaptionRuleSpec): String {
    val spoken = if (r.match == "*") stringResource(R.string.captions_any) else languageName(r.match)
    if (r.action == CaptionAction.Off) return stringResource(R.string.captions_row_off, spoken)
    return stringResource(R.string.captions_row_on, spoken, languageName(r.lang ?: "en"), actionText(r.action))
}

@Composable
private fun actionText(a: CaptionAction): String = stringResource(
    when (a) {
        CaptionAction.Off -> R.string.captions_action_off
        CaptionAction.Uploaded -> R.string.captions_action_uploaded
        CaptionAction.Auto -> R.string.captions_action_auto
        CaptionAction.Translate -> R.string.captions_action_translate
    },
)

@Composable
private fun CaptionSample(size: CaptionSize, background: CaptionBackground) {
    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.Center) {
        Surface(color = Color.Black.copy(alpha = background.opacity.toFloat()), shape = MaterialTheme.shapes.small, modifier = Modifier.testTag("caption-sample")) {
            Text(
                stringResource(R.string.captions_sample),
                color = Color.White,
                fontSize = (10 + size.fontSize * 5).sp,
                lineHeight = ((10 + size.fontSize * 5) * 1.25).sp,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RuleDialog(
    initial: CaptionRuleSpec,
    isNew: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onDismiss: () -> Unit,
    onSave: (CaptionRuleSpec) -> Unit,
    onDelete: () -> Unit,
    onMove: (Int) -> Unit,
) {
    var match by rememberSaveable { mutableStateOf(initial.match) }
    var action by rememberSaveable { mutableStateOf(initial.action) }
    var lang by rememberSaveable { mutableStateOf(initial.lang ?: "en") }
    val languages = (COMMON_LANGUAGES + listOfNotNull(match.takeIf { it != "*" }, lang)).distinct().sortedBy { languageName(it) }
    OutOfPictureInPicture {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(if (isNew) R.string.captions_rule_add else R.string.captions_rule_edit)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Dropdown(stringResource(R.string.captions_rule_match), if (match == "*") stringResource(R.string.captions_any) else languageName(match), listOf("*" to stringResource(R.string.captions_any)) + languages.map { it to languageName(it) }, "match") { match = it }
                    Dropdown(stringResource(R.string.captions_rule_action), actionText(action), CaptionAction.entries.map { it to actionText(it) }, "action") { action = it }
                    if (action != CaptionAction.Off) {
                        Dropdown(stringResource(R.string.captions_rule_lang), languageName(lang), languages.map { it to languageName(it) }, "lang") { lang = it }
                    }
                    if (!isNew) {
                        Row {
                            IconButton(onClick = { onMove(-1) }, enabled = canMoveUp) { Icon(Icons.Filled.ArrowUpward, contentDescription = stringResource(R.string.captions_rule_up)) }
                            IconButton(onClick = { onMove(1) }, enabled = canMoveDown) { Icon(Icons.Filled.ArrowDownward, contentDescription = stringResource(R.string.captions_rule_down)) }
                            IconButton(onClick = onDelete, modifier = Modifier.testTag("rule-delete")) { Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.captions_rule_delete), tint = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { onSave(CaptionRuleSpec(match, action, if (action == CaptionAction.Off) null else lang)) }, modifier = Modifier.testTag("rule-save")) { Text(stringResource(R.string.settings_save)) }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.settings_cancel)) } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> Dropdown(label: String, value: String, options: List<Pair<T, String>>, tag: String, onSelect: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = value,
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth().testTag("dropdown-$tag"),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (v, text) -> DropdownMenuItem(text = { Text(text) }, onClick = { expanded = false; onSelect(v) }) }
        }
    }
}

// ---- appearance, content ----

@Composable
private fun AppearancePage(s: SettingsState, change: (SettingsState) -> Unit) {
    val themes = listOf(ThemeMode.System to R.string.appearance_theme_system, ThemeMode.Light to R.string.appearance_theme_light, ThemeMode.Dark to R.string.appearance_theme_dark).map { (v, r) -> v to stringResource(r) }
    ChoiceRow(stringResource(R.string.appearance_theme), themes.first { it.first == s.themeMode }.second, themes, s.themeMode, tag = "theme") { change(s.copy(themeMode = it)) }
    SwitchRow(stringResource(R.string.appearance_dynamic), s.dynamicColor, enabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S, tag = "dynamic") { change(s.copy(dynamicColor = it)) }
    val tabs = listOf(
        StartTab.Home to R.string.settings_tab_home, StartTab.Channels to R.string.settings_tab_subscriptions, StartTab.You to R.string.settings_tab_you,
    ).map { (v, r) -> v to stringResource(r) }
    ChoiceRow(stringResource(R.string.appearance_start_tab), tabs.first { it.first == s.startTab }.second, tabs, s.startTab, tag = "start-tab") { change(s.copy(startTab = it)) }
}

@Composable
private fun ContentPage(s: SettingsState, change: (SettingsState) -> Unit, content: ContentActions, snackbar: SnackbarHostState) {
    val scope = rememberCoroutineScope()
    val done = stringResource(R.string.content_reset_hidden_done)
    SwitchRow(stringResource(R.string.content_hide_shorts), s.hideShorts, tag = "hide-shorts") { change(s.copy(hideShorts = it)) }
    SwitchRow(stringResource(R.string.content_sponsorblock), s.sponsorBlock, tag = "sponsorblock") { change(s.copy(sponsorBlock = it)) }
    SwitchRow(stringResource(R.string.content_sponsorblock_toast), s.sponsorBlockToast, enabled = s.sponsorBlock, tag = "sponsorblock-toast") { change(s.copy(sponsorBlockToast = it)) }
    SponsorChoiceRows(s, change)
    SwitchRow(stringResource(R.string.content_dearrow), s.deArrow, tag = "dearrow") { change(s.copy(deArrow = it)) }
    SwitchRow(stringResource(R.string.content_dearrow_titles), s.deArrowTitlesOnly, enabled = s.deArrow, tag = "dearrow-titles") { change(s.copy(deArrowTitlesOnly = it)) }
    val any = content.hiddenChannels > 0
    ListItem(
        headlineContent = { Text(stringResource(R.string.content_reset_hidden)) },
        trailingContent = { Text(content.hiddenChannels.toString(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) },
        modifier = Modifier.clickable(enabled = any) {
            content.onResetHiddenChannels()
            scope.launch { snackbar.notice(done) }
        }.testTag("reset-hidden"),
        colors = if (any) ListItemDefaults.colors() else ListItemDefaults.colors(headlineColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)),
    )
}

/** One selector per SponsorBlock category: off, a Skip button, or skipping at once. */
@Composable
private fun SponsorChoiceRows(s: SettingsState, change: (SettingsState) -> Unit) {
    val all = listOf(
        SponsorChoice.Off to stringResource(R.string.sb_choice_off),
        SponsorChoice.Manual to stringResource(R.string.sb_choice_manual),
        SponsorChoice.Automatic to stringResource(R.string.sb_choice_automatic),
        SponsorChoice.Timeline to stringResource(R.string.sb_choice_timeline),
    )
    val labels = mapOf(
        "sponsor" to it.micheledg.materialious.ui.R.string.sb_category_sponsor, "selfpromo" to it.micheledg.materialious.ui.R.string.sb_category_selfpromo, "interaction" to it.micheledg.materialious.ui.R.string.sb_category_interaction,
        "intro" to it.micheledg.materialious.ui.R.string.sb_category_intro, "outro" to it.micheledg.materialious.ui.R.string.sb_category_outro, "preview" to it.micheledg.materialious.ui.R.string.sb_category_preview,
        "filler" to it.micheledg.materialious.ui.R.string.sb_category_filler, "music_offtopic" to it.micheledg.materialious.ui.R.string.sb_category_music_offtopic,
    )
    SponsorBlockCategories.LISTED.forEach { category ->
        val current = s.sponsorChoices[category] ?: SponsorChoice.Off
        // "Seek bar only" is the web's, offered only while it is what is stored.
        val choices = all.filter { it.first != SponsorChoice.Timeline || current == SponsorChoice.Timeline }
        ChoiceRow(
            stringResource(labels.getValue(category)), choices.first { it.first == current }.second, choices, current,
            tag = "sb-$category", enabled = s.sponsorBlock,
        ) { picked ->
            change(s.copy(sponsorChoices = if (picked == SponsorChoice.Off) s.sponsorChoices - category else s.sponsorChoices + (category to picked)))
        }
    }
}

// ---- about ----

@Composable
private fun AboutPage(about: AboutInfo, s: SettingsState, snackbar: SnackbarHostState, updates: UpdateActions) {
    var licences by rememberSaveable { mutableStateOf(false) }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val copied = stringResource(R.string.about_diagnostics_copied)
    ListItem(
        headlineContent = { Text(stringResource(R.string.about_version)) },
        trailingContent = { Text("${about.versionName} (${about.versionCode})", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) },
    )
    UpdateRow(updates)
    ListItem(headlineContent = { Text(stringResource(R.string.about_licences)) }, modifier = Modifier.clickable { licences = true }.testTag("licences"))
    ListItem(
        headlineContent = { Text(stringResource(R.string.about_diagnostics)) },
        modifier = Modifier.clickable {
            scope.launch {
                clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("diagnostics", Diagnostics.text(about, s))))
                snackbar.notice(copied)
            }
        }.testTag("diagnostics"),
    )
    if (licences) {
        OutOfPictureInPicture {
            AlertDialog(
                onDismissRequest = { licences = false },
                title = { Text(stringResource(R.string.about_licences)) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        LICENCES.forEach { (name, licence) ->
                            ListItem(headlineContent = { Text(name) }, trailingContent = { Text(licence) }, colors = ListItemDefaults.colors(containerColor = Color.Transparent))
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { licences = false }) { Text(stringResource(R.string.settings_close)) } },
            )
        }
    }
}

@Composable
private fun UpdateRow(updates: UpdateActions) {
    val status = updates.status
    ListItem(
        headlineContent = { Text(stringResource(R.string.about_check_updates)) },
        supportingContent = when (status) {
            UpdateStatus.Idle -> null
            UpdateStatus.Checking -> ({ Text(stringResource(R.string.update_checking)) })
            UpdateStatus.UpToDate -> ({ Text(stringResource(R.string.update_up_to_date)) })
            UpdateStatus.Failed -> ({ Text(stringResource(R.string.update_failed)) })
            is UpdateStatus.Available -> ({ Text(stringResource(R.string.update_available, status.version)) })
        },
        trailingContent = if (status is UpdateStatus.Available) {
            { TextButton(onClick = updates.onDownload, modifier = Modifier.testTag("update-download")) { Text(stringResource(R.string.update_download)) } }
        } else null,
        modifier = Modifier.clickable(enabled = status != UpdateStatus.Checking, onClick = updates.onCheck).testTag("check-updates"),
    )
}
