package it.micheledg.materialious.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.WatchLater
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import it.micheledg.materialious.R
import it.micheledg.materialious.app.profiles.Profile
import it.micheledg.materialious.data.DataServices
import it.micheledg.materialious.data.HistoryEntry
import it.micheledg.materialious.ui.Thumbnail
import it.micheledg.materialious.ui.VideoCardModel

/**
 * "You", as in the YouTube app: the profile, a row of what was watched last, the playlists, settings, and the other
 * accounts on this device to switch to.
 */
@Composable
fun YouScreen(profile: Profile, profiles: List<Profile>, services: DataServices?, actions: ShellActions) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
            item {
                ListItem(
                    leadingContent = { ProfileAvatar(profile, size = 56.dp) },
                    headlineContent = { Text(profile.label) },
                    supportingContent = { Text(profile.username) },
                )
            }
            if (services != null && services.history.available) item { HistoryPreview(services, actions) }
            if (services != null && services.playlists.providers.isNotEmpty()) item {
                ListItem(
                    modifier = Modifier.clickable(onClick = actions.onOpenWatchLater),
                    leadingContent = { Icon(Icons.Filled.WatchLater, contentDescription = null) },
                    headlineContent = { Text(stringResource(R.string.you_watch_later)) },
                )
            }
            if (services != null && services.playlists.providers.isNotEmpty()) item {
                ListItem(
                    modifier = Modifier.clickable(onClick = actions.onOpenLiked),
                    leadingContent = { Icon(Icons.Filled.ThumbUp, contentDescription = null) },
                    headlineContent = { Text(stringResource(R.string.you_liked)) },
                )
            }
            item {
                ListItem(
                    modifier = Modifier.clickable(onClick = actions.onOpenPlaylists),
                    leadingContent = { Icon(Icons.AutoMirrored.Filled.PlaylistPlay, contentDescription = null) },
                    headlineContent = { Text(stringResource(R.string.tab_playlists)) },
                )
            }
            item {
                ListItem(
                    modifier = Modifier.clickable(onClick = actions.onOpenSettings),
                    leadingContent = { Icon(Icons.Filled.Settings, contentDescription = null) },
                    headlineContent = { Text(stringResource(R.string.settings)) },
                )
            }
            item { HorizontalDivider() }
            items(profiles.filter { it.id != profile.id }, key = { it.id }) { p ->
                ListItem(
                    modifier = Modifier.clickable { actions.onSwitchProfile(p) },
                    leadingContent = { ProfileAvatar(p, size = 40.dp) },
                    headlineContent = { Text(p.label) },
                    trailingContent = { if (p.hasPin) Icon(Icons.Filled.Lock, contentDescription = stringResource(R.string.pin)) },
                )
            }
            item {
                ListItem(
                    modifier = Modifier.clickable(onClick = actions.onAddProfile),
                    leadingContent = { Icon(Icons.Filled.Add, contentDescription = null) },
                    headlineContent = { Text(stringResource(R.string.add_profile)) },
                )
            }
        }
    }
}

/** The last videos watched, a row to scroll sideways, and "View all" for the whole history. Nothing shows while loading or when empty. */
@Composable
private fun HistoryPreview(services: DataServices, actions: ShellActions) {
    val recent by produceState<List<HistoryEntry>>(emptyList(), services) {
        value = try { services.history.page(1).take(12) } catch (e: kotlin.coroutines.cancellation.CancellationException) { throw e } catch (e: Exception) { emptyList() }
    }
    if (recent.isEmpty()) return
    Column {
        ListItem(
            headlineContent = { Text(stringResource(R.string.tab_history), style = MaterialTheme.typography.titleMedium) },
            trailingContent = { TextButton(onClick = actions.onOpenHistory) { Text(stringResource(R.string.view_all)) } },
        )
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(bottom = 8.dp)) {
            items(recent, key = { it.videoId }) { e ->
                val m = VideoCardModel.from(e)
                Column(Modifier.width(160.dp).clip(MaterialTheme.shapes.medium).clickable { actions.onOpenVideo(e.videoId) }) {
                    Box(Modifier.clip(MaterialTheme.shapes.medium)) {
                        Thumbnail(m.thumbnailUrl, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                        it.micheledg.materialious.ui.WatchedBar(m, Modifier.align(Alignment.BottomCenter))
                    }
                    Text(m.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                    Text(m.channel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
