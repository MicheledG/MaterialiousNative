package it.micheledg.materialious.app.ui

import it.micheledg.materialious.ui.LocalPictureInPicture
import it.micheledg.materialious.ui.OutOfPictureInPicture
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import it.micheledg.materialious.feed.Profiles
import it.micheledg.materialious.settings.ChannelChoice
import it.micheledg.materialious.settings.FeedGroup
import it.micheledg.materialious.settings.GroupEditor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import it.micheledg.materialious.R
import it.micheledg.materialious.data.VideoItem
import it.micheledg.materialious.data.Subscription
import it.micheledg.materialious.feed.Priority
import it.micheledg.materialious.feed.Profile

/**
 * What Home and the channel list read from the feed engine and ask of it. The defaults are an engine that has
 * learned nothing and offers no controls, which is how screens and tests without an account see it.
 */
class HomeActions(
    /** The last list Home showed, kept while Home is off screen. */
    val ranking: it.micheledg.materialious.ui.RankedSlot<Pair<HomeChip, HomeFeed>>? = null,
    /** The order it was in. */
    val order: ShownOrder? = null,
    val profile: Profile = Profile.EMPTY,
    /** Changes when Home must be ranked again for a reason the profile's preferences do not show (an import, a merge). */
    val epoch: Int = 0,
    /** The channels followed, for the group editor; null while they are being read. */
    val channels: List<Subscription>? = emptyList(),
    /** The channels could not be read; [onRetryChannels] reads them again. */
    val channelsFailed: Boolean = false,
    val onRetryChannels: () -> Unit = {},
    /** A card was on screen long enough to count; null leaves impressions uncounted. */
    val onImpression: ((videoId: String, channelId: String) -> Unit)? = null,
    /** videoId to times its card was shown on this device; read when Home is ranked. */
    val seen: () -> Map<String, Int> = { emptyMap() },
    /** A card was opened from Home. */
    val onCardOpened: (channelId: String) -> Unit = {},
    /** Null hides the priority choices. */
    val onSetPriority: ((channelId: String, Priority) -> Unit)? = null,
    /** [id] null creates a group. Null hides the group controls. */
    val onSaveGroup: ((id: String?, name: String, channelIds: List<String>) -> Unit)? = null,
    val onDeleteGroup: ((id: String) -> Unit)? = null,
    /** The videos the search finds for a topic chip; null leaves the chip to what is already loaded. */
    val onTopic: (suspend (token: String) -> List<VideoItem>)? = null,
)

/** The channels as the group editor lists them; null while they are being read. */
internal fun HomeActions.channelChoices(): List<ChannelChoice>? = channels?.map { ChannelChoice(it.authorId, it.author) }?.sortedBy { it.name.lowercase() }

/** The words for a reason code of the engine, for the "Why this video" sheet. [titleOf] names a watched video. */
@Composable
fun reasonText(reason: String, titleOf: (videoId: String) -> String?): String = when {
    reason.startsWith("because:") -> stringResource(R.string.why_because, titleOf(reason.removePrefix("because:")).orEmpty())
    reason.startsWith("topic:") -> stringResource(R.string.why_topic, reason.removePrefix("topic:"))
    reason.startsWith("followTopic:") -> stringResource(R.string.why_follow, reason.removePrefix("followTopic:"))
    reason == "subscribed" -> stringResource(R.string.why_subscribed)
    reason == "takeoutChannel" -> stringResource(R.string.why_takeout)
    reason == "trending" -> stringResource(R.string.why_trending)
    reason == "continue" -> stringResource(R.string.why_continue)
    else -> stringResource(R.string.why_explore)
}

/** The sheet behind "Why this video": the reason and nothing else. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WhySheet(title: String, reason: String, titleOf: (String) -> String?, onDismiss: () -> Unit) {
    OutOfPictureInPicture {
        ModalBottomSheet(onDismissRequest = onDismiss) {
            Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 32.dp).testTag("why-sheet")) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(reasonText(reason, titleOf), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 12.dp))
            }
        }
    }
}

/**
 * The bell of a channel row, as in the YouTube app: its icon says how often the channel shows on Home, its menu changes
 * that, puts the channel in a group and unsubscribes.
 */
@Composable
fun ChannelMenu(channel: Subscription, home: HomeActions, initiallyOpen: Boolean = false, onUnsubscribe: (() -> Unit)? = null) {
    if (home.onSetPriority == null && home.onSaveGroup == null && onUnsubscribe == null) return
    var open by rememberSaveable(channel.authorId) { mutableStateOf(initiallyOpen) }
    var grouping by rememberSaveable(channel.authorId) { mutableStateOf(false) }
    var creating by rememberSaveable(channel.authorId) { mutableStateOf(false) }
    val current = Profiles.priorityOf(home.profile, channel.authorId)
    Box {
        val icon = when (current) {
            Priority.More -> Icons.Filled.NotificationsActive
            Priority.Normal -> Icons.Filled.Notifications
            Priority.Less, Priority.Never -> Icons.Filled.NotificationsOff
        }
        val state = stringResource(priorityLabel(current))
        IconButton(onClick = { open = true }, modifier = Modifier.testTag("channel-menu-${channel.authorId}").semantics { stateDescription = state }) {
            Icon(icon, contentDescription = stringResource(R.string.channel_more_options, channel.author))
        }
        DropdownMenu(expanded = open && !LocalPictureInPicture.current, onDismissRequest = { open = false }) {
            home.onSetPriority?.let { set ->
                Text(stringResource(R.string.channel_home_priority), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                Priority.entries.forEach { p ->
                    DropdownMenuItem(
                        text = { Text(stringResource(priorityLabel(p))) },
                        trailingIcon = { if (p == current) Icon(Icons.Filled.Check, contentDescription = null) },
                        onClick = { open = false; set(channel.authorId, p) },
                        modifier = Modifier.testTag("priority-${p.wire}"),
                    )
                }
            }
            if (home.onSaveGroup != null) {
                if (home.onSetPriority != null) HorizontalDivider()
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.channel_add_to_group)) },
                    onClick = { open = false; grouping = true },
                    modifier = Modifier.testTag("add-to-group"),
                )
            }
            onUnsubscribe?.let { leave ->
                if (home.onSetPriority != null || home.onSaveGroup != null) HorizontalDivider()
                DropdownMenuItem(
                    text = { Text(stringResource(it.micheledg.materialious.ui.R.string.unsubscribe)) },
                    onClick = { open = false; leave() },
                    modifier = Modifier.testTag("unsubscribe-${channel.authorId}"),
                )
            }
        }
    }
    if (grouping) {
        val groups = Profiles.activeGroups(home.profile)
        OutOfPictureInPicture {
            AlertDialog(
                onDismissRequest = { grouping = false },
                title = { Text(channel.author, maxLines = 2) },
                text = {
                    Column {
                        groups.forEach { g ->
                            val on = channel.authorId in g.channelIds
                            Row(
                                Modifier.fillMaxWidth().toggleable(value = on, role = Role.Checkbox, onValueChange = { add ->
                                    home.onSaveGroup?.invoke(g.id, g.name, if (add) g.channelIds + channel.authorId else g.channelIds - channel.authorId)
                                }).heightIn(min = 48.dp).testTag("group-toggle-${g.id}"),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked = on, onCheckedChange = null)
                                Text(g.name, Modifier.padding(start = 12.dp))
                            }
                        }
                        TextButton(onClick = { grouping = false; creating = true }, modifier = Modifier.testTag("group-create")) { Text(stringResource(R.string.home_group_new)) }
                    }
                },
                confirmButton = { TextButton(onClick = { grouping = false }) { Text(stringResource(R.string.done)) } },
            )
        }
    }
    if (creating) {
        GroupEditor(
            null, home.channelChoices(),
            onDismiss = { creating = false }, onSave = { name, ids -> creating = false; home.onSaveGroup?.invoke(null, name, ids) }, onDelete = null,
            preselected = listOf(channel.authorId), failed = home.channelsFailed, onRetry = home.onRetryChannels,
        )
    }
}

fun priorityLabel(p: Priority): Int = when (p) {
    Priority.More -> R.string.priority_more
    Priority.Normal -> R.string.priority_normal
    Priority.Less -> R.string.priority_less
    Priority.Never -> R.string.priority_never
}
