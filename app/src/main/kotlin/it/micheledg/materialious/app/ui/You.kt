package it.micheledg.materialious.app.ui

import it.micheledg.materialious.ui.LocalPictureInPicture
import it.micheledg.materialious.ui.OutOfPictureInPicture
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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.WatchLater
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import it.micheledg.materialious.data.PlaylistSummary
import it.micheledg.materialious.playlists.playlistTitle
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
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
import it.micheledg.materialious.ui.ProblemKind
import it.micheledg.materialious.ui.ProblemRow
import it.micheledg.materialious.ui.Thumbnail
import it.micheledg.materialious.ui.problemOf
import it.micheledg.materialious.ui.VideoCardModel

/**
 * "You", as in the YouTube app: the profile (its header opens the Accounts sheet), what was watched last, the
 * playlists, Watch later and Liked videos. Settings is the gear in the top bar.
 */
@Composable
fun YouScreen(profile: Profile, profiles: List<Profile>, services: DataServices?, actions: ShellActions) {
    var reload by remember { mutableIntStateOf(0) }
    // What the last read of each shelf ran into; it shows only where there is nothing to show instead.
    var playlistsProblem by remember(services) { mutableStateOf<ProblemKind?>(null) }
    var historyProblem by remember(services) { mutableStateOf<ProblemKind?>(null) }
    val playlists by produceState<List<PlaylistSummary>>(emptyList(), services, reload) {
        val repo = services?.playlists ?: return@produceState
        if (repo.providers.isEmpty()) return@produceState
        var force = reload > 0
        repo.changes.collect {
            value = try {
                repo.summaries(force).also { playlistsProblem = null; force = false }
            } catch (e: kotlin.coroutines.cancellation.CancellationException) { throw e } catch (e: Exception) { playlistsProblem = problemOf(e); value }
        }
    }
    // Null while the first read runs; a later visit starts from what the last one read.
    val recent by produceState(services?.history?.latest?.take(HISTORY_SHELF_SIZE), services, reload) {
        val repo = services?.history?.takeIf { it.available } ?: run { value = emptyList(); return@produceState }
        value = try {
            repo.recent().take(HISTORY_SHELF_SIZE).also { historyProblem = null }
        } catch (e: kotlin.coroutines.cancellation.CancellationException) { throw e } catch (e: Exception) { historyProblem = problemOf(e); value.orEmpty() }
    }
    val scope = rememberCoroutineScope()
    YouContent(profile, profiles, services, actions, playlists, recent, historyProblem = historyProblem, playlistsProblem = playlistsProblem, onRetry = { reload++ }) { id ->
        scope.launch { runCatching { services?.history?.delete(id) }; reload++ }
    }
}

/** How many of the latest watched videos the shelf shows. */
const val HISTORY_SHELF_SIZE = 15

/**
 * [playlists] are the lists the viewer made; Watch later and Liked videos have their own rows. [history] is the
 * latest watched, newest first. The History and Playlists headers, with "View all", always show, so the full screens
 * stay one tap away when a shelf is empty (history off, nothing watched yet); only the shelf under them goes.
 * The header opens the Accounts sheet; [accountsOpen] is where the sheet starts (a screenshot opens it).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YouContent(
    profile: Profile, profiles: List<Profile>, services: DataServices?, actions: ShellActions,
    playlists: List<PlaylistSummary> = emptyList(),
    /** Null while it is being read. */
    history: List<HistoryEntry>? = emptyList(),
    accountsOpen: Boolean = false,
    /** Why a shelf could not be read; one line says it, in the first shelf left empty by it. */
    historyProblem: ProblemKind? = null,
    playlistsProblem: ProblemKind? = null,
    onRetry: () -> Unit = {},
    onRemoveFromHistory: (String) -> Unit = {},
) {
    val shelf = playlists.filter { !it.isWatchLater && !it.isLiked }
    val historyFailed = historyProblem?.takeIf { history != null && history.isEmpty() }
    val playlistsFailed = playlistsProblem?.takeIf { shelf.isEmpty() && historyFailed == null }
    var accounts by rememberSaveable { mutableStateOf(accountsOpen) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
            item {
                ListItem(
                    modifier = Modifier.clickable { accounts = true },
                    leadingContent = { ProfileAvatar(profile, size = 72.dp) },
                    headlineContent = { Text(profile.label, style = MaterialTheme.typography.headlineSmall) },
                    supportingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("@${profile.username}", maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, modifier = Modifier.size(20.dp))
                        }
                    },
                )
            }
            item { SectionHeader(stringResource(R.string.tab_history), actions.onOpenHistory) }
            if (history == null) item { it.micheledg.materialious.ui.ShelfSkeleton() }
            else if (history.isNotEmpty()) item { HistoryShelf(history, actions.onOpenVideo, onRemoveFromHistory) }
            if (historyFailed != null) item { ProblemRow(historyFailed, onRetry) }
            item { SectionHeader(stringResource(R.string.tab_playlists), actions.onOpenPlaylists) }
            if (playlistsFailed != null) item { ProblemRow(playlistsFailed, onRetry) }
            if (shelf.isNotEmpty()) item { PlaylistShelf(shelf, actions.onOpenPlaylist) }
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
        }
    }
    if (accounts) AccountsSheet(profile, profiles, actions, onDismiss = { accounts = false })
}

/** Every profile on this device, the one in use checked, and "Add profile" last. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountsSheet(profile: Profile, profiles: List<Profile>, actions: ShellActions, onDismiss: () -> Unit) {
    OutOfPictureInPicture {
        ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Text(stringResource(R.string.accounts), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            LazyColumn {
                items(profiles, key = { it.id }, contentType = { "profile" }) { p ->
                    ListItem(
                        colors = it.micheledg.materialious.ui.sheetItemColors(),
                        modifier = Modifier.clickable { onDismiss(); if (p.id != profile.id) actions.onSwitchProfile(p) },
                        leadingContent = { ProfileAvatar(p, size = 40.dp) },
                        headlineContent = { Text(p.label) },
                        supportingContent = { Text("@${p.username}") },
                        trailingContent = {
                            when {
                                p.id == profile.id -> Icon(Icons.Filled.Check, contentDescription = stringResource(R.string.current_profile))
                                p.hasPin -> Icon(Icons.Filled.Lock, contentDescription = stringResource(R.string.pin))
                            }
                        },
                    )
                }
                item {
                    ListItem(
                        colors = it.micheledg.materialious.ui.sheetItemColors(),
                        modifier = Modifier.clickable { onDismiss(); actions.onAddProfile() },
                        leadingContent = { Icon(Icons.Outlined.PersonAdd, contentDescription = null) },
                        headlineContent = { Text(stringResource(R.string.add_profile)) },
                    )
                }
            }
        }
    }
}

/** A shelf's title with "View all" on its right. */
@Composable
private fun SectionHeader(title: String, onViewAll: () -> Unit) {
    ListItem(
        headlineContent = { Text(title, style = MaterialTheme.typography.titleMedium) },
        trailingContent = { TextButton(onClick = onViewAll) { Text(stringResource(R.string.view_all)) } },
    )
}

/** The last videos watched, a row to scroll sideways. A long press offers removal. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HistoryShelf(items: List<HistoryEntry>, onOpenVideo: (String) -> Unit, onRemove: (String) -> Unit) {
    Column {
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(bottom = 8.dp)) {
            items(items, key = { it.videoId }) { e ->
                val m = VideoCardModel.from(e)
                var menu by remember { mutableStateOf(false) }
                Box {
                    Column(Modifier.width(160.dp).clip(MaterialTheme.shapes.medium).combinedClickable(onClick = { onOpenVideo(e.videoId) }, onLongClick = { menu = true })) {
                        Box(Modifier.clip(MaterialTheme.shapes.medium)) {
                            Thumbnail(m.thumbnailUrl, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                            it.micheledg.materialious.ui.WatchedBar(m, Modifier.align(Alignment.BottomCenter))
                        }
                        Text(m.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                        Text(m.channel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    DropdownMenu(expanded = menu && !LocalPictureInPicture.current, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(it.micheledg.materialious.history.R.string.remove_from_history)) },
                            onClick = { menu = false; onRemove(e.videoId) },
                        )
                    }
                }
            }
        }
    }
}

/** The viewer's own playlists as a row of cards. */
@Composable
fun PlaylistShelf(items: List<PlaylistSummary>, onOpen: (String) -> Unit) {
    Column {
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(bottom = 8.dp)) {
            items(items, key = { it.playlistId }) { p ->
                Column(Modifier.width(160.dp).clip(MaterialTheme.shapes.medium).clickable { onOpen(p.playlistId) }) {
                    Box(Modifier.clip(MaterialTheme.shapes.medium)) {
                        Thumbnail(p.thumbnail.takeIf { it.isNotBlank() }, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                        Surface(
                            modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp),
                            shape = MaterialTheme.shapes.extraSmall,
                            color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.8f),
                            contentColor = Color.White,
                        ) {
                            Row(Modifier.padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.AutoMirrored.Filled.PlaylistPlay, contentDescription = null, modifier = Modifier.size(14.dp))
                                Text(p.videoCount.toString(), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                    Text(playlistTitle(p.title), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                    Text(
                        pluralStringResource(it.micheledg.materialious.ui.R.plurals.videos_count, p.videoCount, p.videoCount),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                    )
                }
            }
        }
    }
}
