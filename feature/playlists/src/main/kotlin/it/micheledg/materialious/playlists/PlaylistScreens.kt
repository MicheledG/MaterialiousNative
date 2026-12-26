package it.micheledg.materialious.playlists

import it.micheledg.materialious.ui.OutOfPictureInPicture
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import it.micheledg.materialious.ui.RowsSkeleton
import it.micheledg.materialious.ui.sheetItemColors
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.WatchLater
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.ui.platform.testTag
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import it.micheledg.materialious.data.DataServices
import it.micheledg.materialious.data.PlaylistPrivacy
import it.micheledg.materialious.data.PlaylistProvider
import it.micheledg.materialious.data.PlaylistSummary
import it.micheledg.materialious.data.PlaylistVideo
import it.micheledg.materialious.data.Thumbs
import it.micheledg.materialious.data.VideoRef
import it.micheledg.materialious.ui.PagedGrid
import it.micheledg.materialious.ui.Placeholder
import it.micheledg.materialious.ui.PlaylistListItem
import it.micheledg.materialious.ui.PlaylistRowModel
import it.micheledg.materialious.ui.Problem
import it.micheledg.materialious.ui.R as UiR
import it.micheledg.materialious.ui.VideoActions
import it.micheledg.materialious.ui.VideoCard
import it.micheledg.materialious.ui.VideoCardModel
import it.micheledg.materialious.ui.VideoListItem
import it.micheledg.materialious.ui.VideoMenuEntry
import it.micheledg.materialious.ui.problemOf

/** The library of playlists: tap one to open it; a button makes a new one. */
@Composable
fun PlaylistsRoute(
    services: DataServices,
    onOpenPlaylist: (playlistId: String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PlaylistsViewModel = viewModel(key = "playlists", factory = PlaylistsViewModel.factory(services)),
    onFailed: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val failed by rememberUpdatedState(onFailed)
    LaunchedEffect(viewModel) { viewModel.failures.collect { failed() } }
    PlaylistsContent(
        state = state, instance = services.instance, providers = viewModel.providers,
        onOpen = onOpenPlaylist, onRetry = { viewModel.load(force = true) },
        onCreate = { title, provider, privacy -> viewModel.create(title, provider, privacy) },
        modifier = modifier,
    )
}

@Composable
fun PlaylistsContent(
    state: Load<List<PlaylistSummary>>,
    instance: String,
    providers: List<PlaylistProvider>,
    onOpen: (String) -> Unit,
    onRetry: () -> Unit,
    onCreate: (String, PlaylistProvider, PlaylistPrivacy) -> Unit,
    modifier: Modifier = Modifier,
    creating: Boolean = false,
) {
    var dialog by rememberSaveable { mutableStateOf(creating) }
    Box(modifier.fillMaxSize()) {
        when (state) {
            Load.Loading -> RowsSkeleton()
            is Load.Failed -> Problem(problemOf(state.error), onRetry)
            is Load.Loaded -> if (state.value.isEmpty()) Placeholder(stringResource(R.string.no_playlists), icon = Icons.AutoMirrored.Filled.PlaylistPlay) else LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 88.dp)) {
                items(state.value, key = { it.playlistId }, contentType = { "playlist" }) { p ->
                    PlaylistListItem(PlaylistRowModel(p.playlistId, playlistTitle(p.title), "", p.videoCount, p.thumbnail.takeIf { it.isNotBlank() }?.let { Thumbs.absolute(it, instance) }), onClick = { onOpen(p.playlistId) })
                }
            }
        }
        if (providers.isNotEmpty()) {
            ExtendedFloatingActionButton(
                onClick = { dialog = true },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text(stringResource(R.string.new_playlist)) },
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            )
        }
    }
    if (dialog) NewPlaylistDialog(providers, onDismiss = { dialog = false }, onCreate = { t, p, pr -> dialog = false; onCreate(t, p, pr) })
}

/** The name field and, when the profile has two places for playlists, the choice between them. */
@Composable
fun NewPlaylistDialog(providers: List<PlaylistProvider>, onDismiss: () -> Unit, onCreate: (String, PlaylistProvider, PlaylistPrivacy) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var provider by remember { mutableStateOf(providers.firstOrNull() ?: PlaylistProvider.Materialious) }
    var privacy by remember { mutableStateOf(PlaylistPrivacy.Private) }
    OutOfPictureInPicture {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.new_playlist)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text(stringResource(R.string.playlist_name)) }, modifier = Modifier.fillMaxWidth())
                    if (providers.size > 1) {
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            providers.forEachIndexed { i, p ->
                                SegmentedButton(
                                    selected = provider == p, onClick = { provider = p },
                                    shape = SegmentedButtonDefaults.itemShape(i, providers.size),
                                    label = { Text(stringResource(if (p == PlaylistProvider.Materialious) R.string.provider_materialious else R.string.provider_invidious), maxLines = 1) },
                                )
                            }
                        }
                    }
                    if (provider == PlaylistProvider.Invidious) {
                        val options = PlaylistPrivacy.entries
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            options.forEachIndexed { i, o ->
                                SegmentedButton(
                                    selected = privacy == o, onClick = { privacy = o },
                                    shape = SegmentedButtonDefaults.itemShape(i, options.size),
                                    label = { Text(stringResource(privacyLabel(o)), maxLines = 1) },
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { onCreate(name, provider, privacy) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.create)) } },
            dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

private fun privacyLabel(p: PlaylistPrivacy) = when (p) {
    PlaylistPrivacy.Private -> R.string.privacy_private
    PlaylistPrivacy.Unlisted -> R.string.privacy_unlisted
    PlaylistPrivacy.Public -> R.string.privacy_public
}

/** The name to show: Watch later is stored under one fixed title and shown in the language of the screen. */
@Composable
fun playlistTitle(stored: String): String = when (stored) {
    it.micheledg.materialious.data.WATCH_LATER_TITLE -> stringResource(R.string.watch_later)
    it.micheledg.materialious.data.LIKED_TITLE -> stringResource(R.string.liked_videos)
    else -> stored
}

/** [onPlay] starts the whole playlist, in its order or (true) shuffled. */
class PlaylistActions(
    val video: VideoActions,
    val onDeleted: () -> Unit,
    val onPlay: (shuffle: Boolean) -> Unit = {},
    /** The playlist's name, once read, for the host's app bar. */
    val onTitle: (String) -> Unit = {},
    /** A rename, delete or removal the server did not take. */
    val onFailed: () -> Unit = {},
)

/** One playlist: title, owner and size, the paged videos, and for the owner rename, delete and remove. */
@Composable
fun PlaylistRoute(
    services: DataServices,
    playlistId: String,
    actions: PlaylistActions,
    modifier: Modifier = Modifier,
    viewModel: PlaylistViewModel = viewModel(key = "playlist:$playlistId", factory = PlaylistViewModel.factory(services, playlistId)),
) {
    val head by viewModel.head.collectAsStateWithLifecycle()
    val name = (head as? Load.Loaded)?.value?.details?.title?.let { playlistTitle(it) }
    LaunchedEffect(name) { name?.let(actions.onTitle) }
    val onFailed by rememberUpdatedState(actions.onFailed)
    LaunchedEffect(viewModel) { viewModel.failures.collect { onFailed() } }
    PlaylistContent(
        head = head, videos = viewModel.videos.collectAsLazyPagingItems(), instance = services.instance, actions = actions,
        onRename = viewModel::rename, onDelete = { viewModel.delete(actions.onDeleted) }, onRemove = viewModel::remove,
        modifier = modifier,
    )
}

@Composable
fun PlaylistContent(
    head: Load<PlaylistViewModel.PlaylistHead>,
    videos: LazyPagingItems<PlaylistVideo>,
    instance: String,
    actions: PlaylistActions,
    onRename: (String, String) -> Unit,
    onDelete: () -> Unit,
    onRemove: (indexId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val owned = (head as? Load.Loaded)?.value?.owned == true
    val removeLabel = stringResource(R.string.remove_from_playlist)
    PagedGrid(
        items = videos, modifier = modifier,
        id = { it.indexId.ifEmpty { it.videoId } },
        header = {
            item(span = { GridItemSpan(maxLineSpan) }) { PlaylistHeader(head, onRename, onDelete, actions.onPlay) }
        },
        empty = {
            val title = (head as? Load.Loaded)?.value?.details?.title
            when (title) {
                it.micheledg.materialious.data.LIKED_TITLE -> Placeholder(stringResource(R.string.liked_empty), icon = Icons.Filled.ThumbUp)
                it.micheledg.materialious.data.WATCH_LATER_TITLE -> Placeholder(stringResource(R.string.watch_later_empty), icon = Icons.Filled.WatchLater)
                else -> Placeholder(stringResource(R.string.playlist_empty), icon = Icons.AutoMirrored.Filled.PlaylistPlay)
            }
        },
    ) { v, mode ->
        val model = VideoCardModel.from(v, instance)
        val itemActions = if (owned && v.indexId.isNotEmpty()) VideoActions(
            actions.video.onOpen, actions.video.onOpenChannel, actions.video.onAddToPlaylist, actions.video.onShare, actions.video.onPlayOnTv, actions.video.onAddToTvQueue,
            extras = listOf(VideoMenuEntry(removeLabel) { onRemove(v.indexId) }), onSaveToWatchLater = actions.video.onSaveToWatchLater, likes = actions.video.likes, queueing = actions.video.queueing,
        ) else actions.video
        if (mode.rows) VideoListItem(model, itemActions) else VideoCard(model, itemActions, edgeToEdge = mode.edgeToEdge)
    }
}

@Composable
private fun PlaylistHeader(head: Load<PlaylistViewModel.PlaylistHead>, onRename: (String, String) -> Unit, onDelete: () -> Unit, onPlay: (Boolean) -> Unit) {
    var renaming by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    when (head) {
        Load.Loading -> Unit
        is Load.Failed -> Unit
        is Load.Loaded -> {
            val d = head.value.details
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(playlistTitle(d.title), style = MaterialTheme.typography.headlineSmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                val count = if (d.videoCount > 0) d.videoCount else d.videos.size
                val meta = listOfNotNull(d.author.takeIf { it.isNotBlank() }, pluralStringResource(UiR.plurals.videos_count, count, count)).joinToString(" · ")
                Text(meta, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (d.description.isNotBlank()) Text(d.description, style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
                if (count > 0) Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onPlay(false) }, modifier = Modifier.testTag("playlist-play")) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                        Text(stringResource(R.string.play_all), maxLines = 1)
                    }
                    FilledTonalButton(onClick = { onPlay(true) }, modifier = Modifier.testTag("playlist-shuffle")) {
                        Icon(Icons.Filled.Shuffle, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                        Text(stringResource(R.string.shuffle), maxLines = 1)
                    }
                }
                val context = androidx.compose.ui.platform.LocalContext.current
                // Watch later and Liked videos are found by their names: neither is renamed or thrown away with all it holds.
                val editable = head.value.owned && d.title != it.micheledg.materialious.data.WATCH_LATER_TITLE && d.title != it.micheledg.materialious.data.LIKED_TITLE
                if (editable || !d.isBackend) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!d.isBackend) TextButton(onClick = { it.micheledg.materialious.ui.sharePlaylist(context, d.playlistId, d.title) }) { Text(stringResource(UiR.string.share)) }
                        if (editable) {
                        if (head.value.renamable) TextButton(onClick = { renaming = true }) { Text(stringResource(R.string.rename)) }
                        TextButton(onClick = { deleting = true }) { Text(stringResource(R.string.delete)) }
                        }
                    }
                }
            }
            if (renaming) {
                var title by remember { mutableStateOf(d.title) }
                var about by remember { mutableStateOf(d.description) }
                OutOfPictureInPicture {
                    AlertDialog(
                        onDismissRequest = { renaming = false },
                        title = { Text(stringResource(R.string.rename)) },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                OutlinedTextField(value = title, onValueChange = { title = it }, singleLine = true, label = { Text(stringResource(R.string.playlist_name)) }, modifier = Modifier.fillMaxWidth())
                                OutlinedTextField(value = about, onValueChange = { about = it }, minLines = 2, maxLines = 4, label = { Text(stringResource(R.string.playlist_description)) }, modifier = Modifier.fillMaxWidth())
                            }
                        },
                        confirmButton = { TextButton(onClick = { renaming = false; onRename(title, about) }, enabled = title.isNotBlank()) { Text(stringResource(R.string.save)) } },
                        dismissButton = { TextButton(onClick = { renaming = false }) { Text(stringResource(R.string.cancel)) } },
                    )
                }
            }
            if (deleting) {
                OutOfPictureInPicture {
                    AlertDialog(
                        onDismissRequest = { deleting = false },
                        title = { Text(stringResource(R.string.delete_playlist_title)) },
                        text = { Text(stringResource(R.string.delete_playlist_body)) },
                        confirmButton = { TextButton(onClick = { deleting = false; onDelete() }) { Text(stringResource(R.string.delete)) } },
                        dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.cancel)) } },
                    )
                }
            }
        }
    }
}

/** The "save to" sheet of a video's menu: tick a playlist to add the video, untick to take it out. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToPlaylistSheet(
    services: DataServices,
    video: VideoRef,
    onDismiss: () -> Unit,
    viewModel: AddToPlaylistViewModel = viewModel(key = "save:${video.videoId}", factory = AddToPlaylistViewModel.factory(services, video)),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val failed by viewModel.failed.collectAsStateWithLifecycle()
    // The model outlives the sheet: the rows may have changed since, and an old failure is not shown again.
    LaunchedEffect(viewModel) { viewModel.load() }
    DisposableEffect(viewModel) { onDispose { viewModel.clearFailure() } }
    OutOfPictureInPicture {
        ModalBottomSheet(onDismissRequest = onDismiss) {
            SaveToContent(state, viewModel.providers, onToggle = viewModel::toggle, onCreate = viewModel::createAndAdd, onRetry = viewModel::load, failed = failed)
        }
    }
}

@Composable
fun SaveToContent(
    state: Load<List<SaveRow>>,
    providers: List<PlaylistProvider>,
    onToggle: (SaveRow) -> Unit,
    onCreate: (String, PlaylistProvider, PlaylistPrivacy) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    creating: Boolean = false,
    failed: Boolean = false,
) {
    var dialog by rememberSaveable { mutableStateOf(creating) }
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        Text(stringResource(R.string.add_to_playlist_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
        if (failed) Text(stringResource(R.string.save_failed), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp))
        when (state) {
            Load.Loading -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            is Load.Failed -> Problem(problemOf(state.error), onRetry)
            is Load.Loaded -> state.value.forEach { row ->
                ListItem(
                    colors = sheetItemColors(),
                    modifier = Modifier.selectable(selected = row.contains, role = Role.Checkbox, enabled = !row.busy) { onToggle(row) },
                    leadingContent = when {
                        row.playlist.isWatchLater -> ({ Icon(Icons.Filled.WatchLater, contentDescription = null) })
                        row.playlist.isLiked -> ({ Icon(Icons.Filled.ThumbUp, contentDescription = null) })
                        else -> null
                    },
                    headlineContent = { Text(playlistTitle(row.playlist.title), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    trailingContent = {
                        if (row.busy) CircularProgressIndicator(Modifier.padding(8.dp), strokeWidth = 2.dp)
                        else Checkbox(checked = row.contains, onCheckedChange = null)
                    },
                )
            }
        }
        if (providers.isNotEmpty()) {
            ListItem(
                colors = sheetItemColors(),
                modifier = Modifier.clickable { dialog = true },
                leadingContent = { Icon(Icons.Filled.PlaylistAdd, contentDescription = null) },
                headlineContent = { Text(stringResource(R.string.new_playlist)) },
            )
        }
    }
    if (dialog) NewPlaylistDialog(providers, onDismiss = { dialog = false }, onCreate = { t, p, pr -> dialog = false; onCreate(t, p, pr) })
}
