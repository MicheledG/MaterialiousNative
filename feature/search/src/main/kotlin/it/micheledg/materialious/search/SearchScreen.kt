package it.micheledg.materialious.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.clickable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import it.micheledg.materialious.data.DataServices
import it.micheledg.materialious.data.SearchDate
import it.micheledg.materialious.data.SearchDuration
import it.micheledg.materialious.data.SearchFilters
import it.micheledg.materialious.data.SearchItem
import it.micheledg.materialious.data.SearchSort
import it.micheledg.materialious.data.SearchType
import it.micheledg.materialious.data.Thumbs
import it.micheledg.materialious.ui.ChannelListItem
import it.micheledg.materialious.ui.PagedGrid
import it.micheledg.materialious.ui.Placeholder
import it.micheledg.materialious.ui.PlaylistListItem
import it.micheledg.materialious.ui.PlaylistRowModel
import it.micheledg.materialious.ui.VideoActions
import it.micheledg.materialious.ui.VideoCard
import it.micheledg.materialious.ui.VideoCardModel
import it.micheledg.materialious.ui.VideoListItem

/** What the shell does when the user picks a result. */
class SearchActions(
    val video: VideoActions,
    val onOpenPlaylist: (playlistId: String) -> Unit,
)

/**
 * Search: the field with its suggestions, the filter chips and the paged results. The shell supplies the
 * profile's [services]; [initialQuery] runs a search on entry (a link or a hashtag).
 */
@Composable
fun SearchRoute(
    services: DataServices,
    actions: SearchActions,
    modifier: Modifier = Modifier,
    initialQuery: String = "",
    viewModel: SearchViewModel = viewModel(key = "search:$initialQuery", factory = SearchViewModel.factory(services, initialQuery)),
) {
    val text by viewModel.text.collectAsStateWithLifecycle()
    val submitted by viewModel.submitted.collectAsStateWithLifecycle()
    val filters by viewModel.filters.collectAsStateWithLifecycle()
    val suggestions by viewModel.suggestions.collectAsStateWithLifecycle()
    val results = viewModel.results.collectAsLazyPagingItems()
    SearchContent(
        text = text, submitted = submitted, filters = filters, suggestions = suggestions, results = results,
        instance = services.instance, actions = actions,
        onText = viewModel::onTextChange, onSubmit = viewModel::submit, onClear = viewModel::clear, onFilters = viewModel::setFilters,
        modifier = modifier,
    )
}

@Composable
fun SearchContent(
    text: String,
    submitted: String?,
    filters: SearchFilters,
    suggestions: List<String>,
    results: LazyPagingItems<SearchItem>,
    instance: String,
    actions: SearchActions,
    onText: (String) -> Unit,
    onSubmit: (String) -> Unit,
    onClear: () -> Unit,
    onFilters: ((SearchFilters) -> SearchFilters) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize()) {
        SearchField(text, onText, onSubmit, onClear)
        FilterRow(filters, onFilters)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            PagedGrid(
                items = results,
                fullSpan = { it !is SearchItem.Video },
                empty = { if (submitted != null) Placeholder(stringResource(R.string.no_results)) },
            ) { item, mode ->
                when (item) {
                    is SearchItem.Video -> {
                        val model = VideoCardModel.from(item.video, instance)
                        if (mode.rows) VideoListItem(model, actions.video) else VideoCard(model, actions.video)
                    }
                    is SearchItem.Channel -> ChannelListItem(
                        item.channel.author, Thumbs.avatar(item.channel.authorThumbnails, instance), item.channel.subCount,
                        onClick = { actions.video.onOpenChannel(item.channel.authorId) }, handle = item.channel.channelHandle,
                    )
                    is SearchItem.Playlist -> PlaylistListItem(PlaylistRowModel.from(item.playlist, instance), onClick = { actions.onOpenPlaylist(item.playlist.playlistId) })
                }
            }
            if (suggestions.isNotEmpty() && text.isNotBlank() && text.trim() != submitted) {
                Suggestions(suggestions, onPick = onSubmit)
            }
        }
    }
}

@Composable
private fun SearchField(text: String, onText: (String) -> Unit, onSubmit: (String) -> Unit, onClear: () -> Unit) {
    OutlinedTextField(
        value = text,
        onValueChange = onText,
        singleLine = true,
        placeholder = { Text(stringResource(R.string.search_hint)) },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = {
            if (text.isNotEmpty()) IconButton(onClick = onClear) { Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.search_clear)) }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSubmit(text) }),
        shape = MaterialTheme.shapes.extraLarge,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun Suggestions(suggestions: List<String>, onPick: (String) -> Unit, modifier: Modifier = Modifier) {
    androidx.compose.material3.Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        LazyColumn {
            items(suggestions) { s ->
                ListItem(
                    headlineContent = { Text(s, maxLines = 2) },
                    leadingContent = { Icon(Icons.Filled.Search, contentDescription = null) },
                    modifier = Modifier.clickable { onPick(s) },
                )
            }
        }
    }
}

@Composable
private fun FilterRow(filters: SearchFilters, onFilters: ((SearchFilters) -> SearchFilters) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        item {
            FilterMenu(
                label = stringResource(R.string.filter_type), current = filters.type, options = SearchType.entries, selected = filters.type != SearchType.All,
                name = { stringResource(typeLabel(it)) }, onPick = { v -> onFilters { it.copy(type = v) } },
            )
        }
        item {
            FilterMenu(
                label = stringResource(R.string.filter_date), current = filters.date, options = SearchDate.entries, selected = filters.date != SearchDate.Any,
                name = { stringResource(dateLabel(it)) }, onPick = { v -> onFilters { it.copy(date = v) } },
            )
        }
        item {
            FilterMenu(
                label = stringResource(R.string.filter_duration), current = filters.duration, options = SearchDuration.entries, selected = filters.duration != SearchDuration.Any,
                name = { stringResource(durationLabel(it)) }, onPick = { v -> onFilters { it.copy(duration = v) } },
            )
        }
        item {
            FilterMenu(
                label = stringResource(R.string.filter_sort), current = filters.sort, options = SearchSort.entries, selected = filters.sort != SearchSort.Relevance,
                name = { stringResource(sortLabel(it)) }, onPick = { v -> onFilters { it.copy(sort = v) } },
            )
        }
    }
}

/** A chip that shows the current choice (or its name when nothing is chosen) and opens the stock menu of choices. */
@Composable
private fun <T> FilterMenu(label: String, current: T, options: List<T>, selected: Boolean, name: @Composable (T) -> String, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = selected,
            onClick = { open = true },
            label = { Text(if (selected) name(current) else label, maxLines = 1) },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { option ->
                DropdownMenuItem(text = { Text(name(option)) }, onClick = { open = false; onPick(option) })
            }
        }
    }
}

private fun typeLabel(t: SearchType) = when (t) {
    SearchType.All -> R.string.type_all
    SearchType.Video -> R.string.type_video
    SearchType.Channel -> R.string.type_channel
    SearchType.Playlist -> R.string.type_playlist
}

private fun dateLabel(d: SearchDate) = when (d) {
    SearchDate.Any -> R.string.date_any
    SearchDate.Today -> R.string.date_today
    SearchDate.Week -> R.string.date_week
    SearchDate.Month -> R.string.date_month
    SearchDate.Year -> R.string.date_year
}

private fun durationLabel(d: SearchDuration) = when (d) {
    SearchDuration.Any -> R.string.duration_any
    SearchDuration.Short -> R.string.duration_short
    SearchDuration.Medium -> R.string.duration_medium
    SearchDuration.Long -> R.string.duration_long
}

private fun sortLabel(s: SearchSort) = when (s) {
    SearchSort.Relevance -> R.string.sort_relevance
    SearchSort.Rating -> R.string.sort_rating
    SearchSort.UploadDate -> R.string.sort_upload_date
    SearchSort.ViewCount -> R.string.sort_view_count
}
