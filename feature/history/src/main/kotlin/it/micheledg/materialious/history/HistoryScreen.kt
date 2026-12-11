package it.micheledg.materialious.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import it.micheledg.materialious.data.DataServices
import it.micheledg.materialious.data.HistoryEntry
import it.micheledg.materialious.ui.PagedGrid
import it.micheledg.materialious.ui.Placeholder
import it.micheledg.materialious.ui.VideoActions
import it.micheledg.materialious.ui.VideoCard
import it.micheledg.materialious.ui.VideoCardModel
import it.micheledg.materialious.ui.VideoListItem
import it.micheledg.materialious.ui.VideoMenuEntry

/** The history tab: what was watched, newest first, with its progress; delete one from the menu or clear all. */
@Composable
fun HistoryRoute(
    services: DataServices,
    actions: VideoActions,
    modifier: Modifier = Modifier,
    state: androidx.compose.foundation.lazy.grid.LazyGridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState(),
    viewModel: HistoryViewModel = viewModel(key = "history", factory = HistoryViewModel.factory(services)),
) {
    HistoryContent(
        available = viewModel.available, entries = viewModel.entries.collectAsLazyPagingItems(),
        actions = actions, onDelete = viewModel::delete, onClear = viewModel::clear, modifier = modifier, state = state,
    )
}

@Composable
fun HistoryContent(
    available: Boolean,
    entries: LazyPagingItems<HistoryEntry>,
    actions: VideoActions,
    onDelete: (videoId: String) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    state: androidx.compose.foundation.lazy.grid.LazyGridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState(),
) {
    if (!available) {
        Placeholder(stringResource(R.string.history_unavailable), modifier)
        return
    }
    var confirming by rememberSaveable { mutableStateOf(false) }
    val removeLabel = stringResource(R.string.remove_from_history)
    val rowActions = VideoActions(
        actions.onOpen, actions.onOpenChannel, actions.onAddToPlaylist, actions.onShare,
        extras = listOf(VideoMenuEntry(removeLabel) { onDelete(it.videoId) }),
    )
    PagedGrid(
        items = entries, modifier = modifier, state = state,
        header = {
            if (entries.itemCount > 0) item(span = { GridItemSpan(maxLineSpan) }) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { confirming = true }) { Text(stringResource(R.string.clear_history)) }
                }
            }
        },
        empty = { Placeholder(stringResource(R.string.history_empty)) },
    ) { entry, mode ->
        val model = VideoCardModel.from(entry)
        if (mode.rows) VideoListItem(model, rowActions) else VideoCard(model, rowActions)
    }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringResource(R.string.clear_history_title)) },
            text = { Text(stringResource(R.string.clear_history_body)) },
            confirmButton = { TextButton(onClick = { confirming = false; onClear() }) { Text(stringResource(R.string.clear)) } },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
