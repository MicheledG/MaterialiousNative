package it.micheledg.materialious.settings

import it.micheledg.materialious.ui.OutOfPictureInPicture
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** Settings, Home feed: how new it should be, the topics, the groups, the Takeout import and the reset. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HomeFeedPage(state: HomeFeedState, actions: HomeFeedActions) {
    var dragging by remember { mutableFloatStateOf(state.discovery.toFloat()) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var creating by rememberSaveable { mutableStateOf(false) }
    var confirmReset by rememberSaveable { mutableStateOf(false) }

    SectionHeader(stringResource(R.string.feed_discovery))
    Column(Modifier.padding(horizontal = 16.dp)) {
        Slider(
            value = dragging, onValueChange = { dragging = it }, valueRange = 0f..100f,
            onValueChangeFinished = { actions.onDiscovery(dragging.toInt()) },
            modifier = Modifier.fillMaxWidth().testTag("discovery-slider"),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.feed_discovery_low), style = MaterialTheme.typography.labelMedium)
            Text(stringResource(R.string.feed_discovery_high), style = MaterialTheme.typography.labelMedium)
        }
    }

    HorizontalDivider(Modifier.padding(top = 16.dp))
    TopicSection(stringResource(R.string.feed_topics_follow), state.follow, "follow", onAdd = { actions.onAddTopic(false, it) }, onRemove = { actions.onRemoveTopic(false, it) })
    TopicSection(stringResource(R.string.feed_topics_block), state.block, "block", onAdd = { actions.onAddTopic(true, it) }, onRemove = { actions.onRemoveTopic(true, it) })

    HorizontalDivider(Modifier.padding(top = 8.dp))
    SectionHeader(stringResource(R.string.feed_groups))
    state.groups.forEach { g ->
        ListItem(
            headlineContent = { Text(g.name) },
            trailingContent = { Text(g.channelIds.size.toString(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) },
            modifier = Modifier.clickable { editing = g.id }.testTag("group-${g.id}"),
        )
    }
    ListItem(
        leadingContent = { Icon(Icons.Filled.Add, contentDescription = null) },
        headlineContent = { Text(stringResource(R.string.feed_group_new)) },
        modifier = Modifier.clickable { creating = true }.testTag("group-new"),
    )

    HorizontalDivider()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> if (uris.isNotEmpty()) actions.onImport(uris) }
    ListItem(
        leadingContent = { if (state.importing) CircularProgressIndicator(Modifier.padding(4.dp), strokeWidth = 2.dp) else Icon(Icons.Filled.Upload, contentDescription = null) },
        headlineContent = { Text(stringResource(R.string.feed_import)) },
        supportingContent = when {
            state.importing -> null
            state.importFailed -> ({ Text(stringResource(R.string.feed_import_failed), color = MaterialTheme.colorScheme.error) })
            state.imported != null -> ({
                val r = state.imported
                Text(
                    listOf(
                        pluralStringResource(R.plurals.feed_import_videos, r.videos, r.videos),
                        pluralStringResource(R.plurals.feed_import_channels, r.channels, r.channels),
                        pluralStringResource(R.plurals.feed_import_subscriptions, r.subscriptions, r.subscriptions),
                    ).joinToString(", "),
                )
            })
            else -> null
        },
        modifier = Modifier.clickable(enabled = !state.importing) { pick.launch(arrayOf("*/*")) }.testTag("feed-import"),
    )
    ListItem(
        leadingContent = { Icon(Icons.Filled.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
        headlineContent = { Text(stringResource(R.string.feed_reset), color = MaterialTheme.colorScheme.error) },
        modifier = Modifier.clickable { confirmReset = true }.testTag("feed-reset"),
    )

    if (confirmReset) {
        OutOfPictureInPicture {
            AlertDialog(
                onDismissRequest = { confirmReset = false },
                title = { Text(stringResource(R.string.feed_reset)) },
                text = { Text(stringResource(R.string.feed_reset_note)) },
                confirmButton = {
                    TextButton(onClick = { confirmReset = false; actions.onReset() }, modifier = Modifier.testTag("feed-reset-confirm")) {
                        Text(stringResource(R.string.feed_reset_confirm), color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = { TextButton(onClick = { confirmReset = false }) { Text(stringResource(R.string.settings_cancel)) } },
            )
        }
    }
    if (creating) {
        GroupEditor(
            null, state.channels, onDismiss = { creating = false }, onSave = { name, ids -> creating = false; actions.onSaveGroup(null, name, ids) }, onDelete = null,
            failed = state.channelsFailed, onRetry = actions.onRetryChannels,
        )
    }
    editing?.let { id ->
        val g = state.groups.firstOrNull { it.id == id }
        if (g == null) editing = null
        else GroupEditor(
            g, state.channels, onDismiss = { editing = null }, onSave = { name, ids -> editing = null; actions.onSaveGroup(id, name, ids) }, onDelete = { editing = null; actions.onDeleteGroup(id) },
            failed = state.channelsFailed, onRetry = actions.onRetryChannels,
        )
    }
}

/** A list of phrases as removable chips, and a field to add one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TopicSection(title: String, phrases: List<String>, tag: String, onAdd: (String) -> Unit, onRemove: (String) -> Unit) {
    var text by rememberSaveable(tag) { mutableStateOf("") }
    SectionHeader(title)
    if (phrases.isNotEmpty()) {
        FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            phrases.forEach { p ->
                InputChip(
                    selected = false, onClick = { onRemove(p) }, label = { Text(p, maxLines = 1) },
                    trailingIcon = { Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.feed_topic_remove, p)) },
                    modifier = Modifier.testTag("topic-$tag-$p"),
                )
            }
        }
    }
    val add = { if (text.isNotBlank()) { onAdd(text); text = "" } }
    OutlinedTextField(
        value = text, onValueChange = { text = it }, singleLine = true,
        placeholder = { Text(stringResource(R.string.feed_topic_hint), maxLines = 1) },
        trailingIcon = { IconButton(onClick = add, enabled = text.isNotBlank()) { Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.feed_topic_add)) } },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { add() }),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("topic-$tag-field"),
    )
}

/** Creates or edits a group: its name and the channels in it. [group] null creates; [onDelete] null hides the delete action. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupEditor(
    group: FeedGroup?,
    channels: List<ChannelChoice>?,
    onDismiss: () -> Unit,
    onSave: (name: String, channelIds: List<String>) -> Unit,
    onDelete: (() -> Unit)?,
    /** The channels ticked when a group is created. */
    preselected: List<String> = emptyList(),
    /** The channels could not be read; [onRetry] reads them again. */
    failed: Boolean = false,
    onRetry: () -> Unit = {},
) {
    var name by rememberSaveable { mutableStateOf(group?.name.orEmpty()) }
    var picked by rememberSaveable { mutableStateOf((group?.channelIds ?: preselected).toSet().toList()) }
    val ok = name.isNotBlank() && picked.isNotEmpty()
    OutOfPictureInPicture {
        Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize()) {
                    TopAppBar(
                        title = { Text(stringResource(if (group == null) R.string.feed_group_new else R.string.feed_group_edit), maxLines = 1) },
                        navigationIcon = { IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.settings_cancel)) } },
                        actions = {
                            onDelete?.let { d -> IconButton(onClick = d, modifier = Modifier.testTag("group-delete")) { Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.feed_group_delete)) } }
                            TextButton(onClick = { onSave(name.trim(), picked) }, enabled = ok, modifier = Modifier.testTag("group-save")) { Text(stringResource(R.string.settings_save)) }
                        },
                    )
                    OutlinedTextField(
                        value = name, onValueChange = { name = it }, singleLine = true,
                        label = { Text(stringResource(R.string.feed_group_name)) },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("group-name"),
                    )
                    if (failed || channels.isNullOrEmpty()) {
                        Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            when {
                                failed -> {
                                    Text(stringResource(R.string.feed_channels_failed), style = MaterialTheme.typography.bodyLarge)
                                    Button(onClick = onRetry) { Text(stringResource(R.string.feed_channels_retry)) }
                                }
                                channels == null -> CircularProgressIndicator()
                                else -> Text(stringResource(R.string.feed_channels_empty), style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    } else LazyColumn(Modifier.fillMaxSize()) {
                        items(channels, key = { it.id }) { c ->
                            val on = c.id in picked
                            ListItem(
                                headlineContent = { Text(c.name, maxLines = 2) },
                                leadingContent = { Checkbox(checked = on, onCheckedChange = null) },
                                modifier = Modifier.toggleable(value = on, role = Role.Checkbox, onValueChange = { picked = if (it) picked + c.id else picked - c.id }).testTag("group-channel-${c.id}"),
                            )
                        }
                    }
                }
            }
        }
    }
}
