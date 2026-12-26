package it.micheledg.materialious.history

import it.micheledg.materialious.ui.OutOfPictureInPicture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.History
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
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
    onFailed: () -> Unit = {},
) {
    val failed by rememberUpdatedState(onFailed)
    LaunchedEffect(viewModel) { viewModel.failures.collect { failed() } }
    val query by viewModel.query.collectAsState()
    HistoryContent(
        available = viewModel.available, entries = viewModel.rows.collectAsLazyPagingItems(),
        actions = actions, onDelete = viewModel::delete, onClear = viewModel::clear, modifier = modifier, state = state,
        query = query, onQuery = { viewModel.query.value = it },
    )
}

@Composable
fun HistoryContent(
    available: Boolean,
    entries: LazyPagingItems<HistoryRow>,
    actions: VideoActions,
    onDelete: (videoId: String) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    state: androidx.compose.foundation.lazy.grid.LazyGridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState(),
    query: String = "",
    onQuery: (String) -> Unit = {},
    /** The clock of the day headings and the "Watched ... ago" lines; a test pins it. */
    nowMillis: Long = System.currentTimeMillis(),
) {
    if (!available) {
        Placeholder(stringResource(R.string.history_unavailable), modifier, Icons.Filled.History)
        return
    }
    var confirming by rememberSaveable { mutableStateOf(false) }
    val removeLabel = stringResource(R.string.remove_from_history)
    val rowActions = VideoActions(
        actions.onOpen, actions.onOpenChannel, actions.onAddToPlaylist, actions.onShare, actions.onPlayOnTv, actions.onAddToTvQueue,
        extras = listOf(VideoMenuEntry(removeLabel) { onDelete(it.videoId) }), onSaveToWatchLater = actions.onSaveToWatchLater, likes = actions.likes, queueing = actions.queueing,
    )
    PagedGrid(
        items = entries, modifier = modifier, state = state, fullSpan = { it is HistoryRow.Day },
        id = { if (it is HistoryRow.Entry) it.entry.videoId else (it as HistoryRow.Day).day },
        header = {
            // The field stays while a query shows nothing, so the words can be changed.
            if (entries.itemCount > 0 || query.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                OutlinedTextField(
                    value = query, onValueChange = onQuery, singleLine = true,
                    placeholder = { Text(stringResource(R.string.history_search)) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { onQuery("") }) { Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.clear)) } },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            if (entries.itemCount > 0 && query.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { confirming = true }) { Text(stringResource(R.string.clear_history)) }
                }
            }
        },
        empty = { Placeholder(stringResource(if (query.isEmpty()) R.string.history_empty else R.string.history_no_match), icon = if (query.isEmpty()) Icons.Filled.History else Icons.Filled.SearchOff) },
    ) { row, mode ->
        when (row) {
            is HistoryRow.Day -> Text(
                dayLabel(row.day, nowMillis), style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            )
            is HistoryRow.Entry -> {
                val model = VideoCardModel.from(row.entry, nowMillis)
                if (mode.rows) VideoListItem(model, rowActions) else VideoCard(model, rowActions, edgeToEdge = mode.edgeToEdge)
            }
        }
    }
    if (confirming) {
        OutOfPictureInPicture {
            AlertDialog(
                onDismissRequest = { confirming = false },
                title = { Text(stringResource(R.string.clear_history_title)) },
                text = { Text(stringResource(R.string.clear_history_body)) },
                confirmButton = { TextButton(onClick = { confirming = false; onClear() }) { Text(stringResource(R.string.clear)) } },
                dismissButton = { TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.cancel)) } },
            )
        }
    }
}

/** Today, Yesterday, or the date in the viewer's language. */
@Composable
private fun dayLabel(day: java.time.LocalDate, nowMillis: Long): String {
    val today = java.time.Instant.ofEpochMilli(nowMillis).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
    return when (day) {
        today -> stringResource(R.string.day_today)
        today.minusDays(1) -> stringResource(R.string.day_yesterday)
        else -> day.format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.FULL).withLocale(java.util.Locale.getDefault()))
    }
}
