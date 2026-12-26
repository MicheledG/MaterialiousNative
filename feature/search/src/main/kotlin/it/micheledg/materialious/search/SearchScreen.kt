package it.micheledg.materialious.search

import it.micheledg.materialious.ui.OutOfPictureInPicture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.filled.SearchOff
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
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material.icons.filled.Tune
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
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
import androidx.compose.ui.focus.focusRequester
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
    /** The result type the screen opens on: Subscriptions' "Add channel" opens it on channels. */
    initialType: SearchType = SearchType.All,
    state: androidx.compose.foundation.lazy.grid.LazyGridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState(),
    /** The back arrow sits in the field's row, as in the YouTube app. */
    onBack: (() -> Unit)? = null,
    saved: androidx.compose.runtime.MutableState<SearchStart> = rememberSaveable(initialQuery, initialType, stateSaver = SearchStart.Saver) { mutableStateOf(SearchStart.of(initialQuery, initialType)) },
    viewModel: SearchViewModel = viewModel(key = "search:$initialQuery:${initialType.name}", factory = SearchViewModel.factory(services, saved.value)),
) {
    val text by viewModel.text.collectAsStateWithLifecycle()
    val submitted by viewModel.submitted.collectAsStateWithLifecycle()
    val filters by viewModel.filters.collectAsStateWithLifecycle()
    val suggestions by viewModel.suggestions.collectAsStateWithLifecycle()
    val results = viewModel.results.collectAsLazyPagingItems()
    val history by viewModel.history.collectAsStateWithLifecycle()
    androidx.compose.runtime.SideEffect { saved.value = SearchStart(text, submitted, filters) }
    SearchContent(
        text = text, submitted = submitted, filters = filters, suggestions = suggestions, results = results,
        instance = services.instance, actions = actions,
        onText = viewModel::onTextChange, onSubmit = viewModel::submit, onClear = viewModel::clear, onFilters = viewModel::setFilters,
        modifier = modifier, state = state,
        history = history, onForget = viewModel::forget, onEdit = viewModel::edit, onBack = onBack,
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
    state: androidx.compose.foundation.lazy.grid.LazyGridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState(),
    history: List<String> = emptyList(),
    onForget: (String) -> Unit = {},
    onEdit: (String) -> Unit = {},
    onBack: (() -> Unit)? = null,
) {
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    // A search closes the keyboard so the results are what is on screen.
    val submit: (String) -> Unit = { q -> keyboard?.hide(); focus.clearFocus(); onSubmit(q) }
    Column(modifier.fillMaxSize()) {
        val field = remember { androidx.compose.ui.focus.FocusRequester() }
        // Opened to type: the field has the keyboard at once. Not again when the user comes back.
        var opened by rememberSaveable { mutableStateOf(false) }
        androidx.compose.runtime.LaunchedEffect(Unit) {
            if (!opened && text.isEmpty() && submitted == null) runCatching { field.requestFocus() }
            opened = true
        }
        SearchField(text, onText, submit, onClear = { onClear(); field.requestFocus() }, onBack = onBack, focus = field)
        // Like YouTube, the filters belong to a search that has run.
        if (submitted != null) FilterRow(filters, onFilters)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            PagedGrid(
                items = results, state = state,
                fullSpan = { it !is SearchItem.Video },
                id = {
                    when (it) {
                        is SearchItem.Video -> "v:${it.video.videoId}"
                        is SearchItem.Channel -> "c:${it.channel.authorId}"
                        is SearchItem.Playlist -> "p:${it.playlist.playlistId}"
                    }
                },
                empty = { if (submitted != null) Placeholder(stringResource(R.string.no_results), icon = Icons.Filled.SearchOff) },
            ) { item, mode ->
                when (item) {
                    is SearchItem.Video -> {
                        val model = VideoCardModel.from(item.video, instance)
                        if (mode.rows) VideoListItem(model, actions.video) else VideoCard(model, actions.video, edgeToEdge = mode.edgeToEdge)
                    }
                    is SearchItem.Channel -> ChannelListItem(
                        item.channel.author, Thumbs.avatar(item.channel.authorThumbnails, instance), item.channel.subCount,
                        onClick = { actions.video.onOpenChannel(item.channel.authorId) }, handle = item.channel.channelHandle,
                    )
                    is SearchItem.Playlist -> PlaylistListItem(PlaylistRowModel.from(item.playlist, instance), onClick = { actions.onOpenPlaylist(item.playlist.playlistId) })
                }
            }
            // Earlier searches fill the empty page; as the user types, the ones that match come first.
            val typed = text.trim()
            val remembered = if (typed.isEmpty()) history else history.filter { it.contains(typed, ignoreCase = true) && !it.equals(typed, ignoreCase = true) }.take(3)
            val shown = if (typed.isEmpty() || typed == submitted) {
                if (typed.isEmpty() && submitted == null) remembered.map { Suggestion(it, remembered = true) } else emptyList()
            } else (remembered.map { Suggestion(it, remembered = true) } + suggestions.filter { s -> remembered.none { it.equals(s, ignoreCase = true) } }.map { Suggestion(it, remembered = false) })
                // Nothing known for these words: they are still one tap away.
                .ifEmpty { listOf(Suggestion(typed, remembered = false)) }
            if (shown.isNotEmpty()) Suggestions(shown, onPick = submit, onForget = onForget, onEdit = onEdit)
            else if (submitted == null && typed.isEmpty()) Placeholder(stringResource(R.string.search_empty), icon = Icons.Filled.Search)
        }
    }
}

@Composable
private fun SearchField(
    text: String,
    onText: (String) -> Unit,
    onSubmit: (String) -> Unit,
    onClear: () -> Unit,
    onBack: (() -> Unit)?,
    focus: androidx.compose.ui.focus.FocusRequester,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val voiceIntent = remember {
        android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
    }
    val voiceAvailable = remember { voiceIntent.resolveActivity(context.packageManager) != null }
    val voice = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let(onSubmit)
    }
    Row(
        Modifier.fillMaxWidth().padding(start = if (onBack == null) 16.dp else 4.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        if (onBack != null) IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.search_back))
        }
        TextField(
            value = text,
            onValueChange = onText,
            singleLine = true,
            placeholder = { Text(stringResource(R.string.search_hint)) },
            trailingIcon = {
                if (text.isNotEmpty()) IconButton(onClick = onClear) { Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.search_clear)) }
                else if (voiceAvailable) IconButton(onClick = { voice.launch(voiceIntent) }) { Icon(Icons.Filled.Mic, contentDescription = stringResource(R.string.search_voice)) }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSubmit(text) }),
            shape = androidx.compose.foundation.shape.CircleShape,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
            ),
            modifier = Modifier.weight(1f).focusRequester(focus),
        )
    }
}

private data class Suggestion(val text: String, val remembered: Boolean)

@Composable
private fun Suggestions(suggestions: List<Suggestion>, onPick: (String) -> Unit, onForget: (String) -> Unit, onEdit: (String) -> Unit, modifier: Modifier = Modifier) {
    androidx.compose.material3.Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        LazyColumn {
            items(suggestions, key = { "${it.remembered}:${it.text}" }, contentType = { "suggestion" }) { s ->
                ListItem(
                    headlineContent = { Text(s.text, maxLines = 2) },
                    leadingContent = { Icon(if (s.remembered) Icons.Filled.History else Icons.Filled.Search, contentDescription = null) },
                    trailingContent = {
                        if (s.remembered) IconButton(onClick = { onForget(s.text) }) { Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.search_forget, s.text)) }
                        else IconButton(onClick = { onEdit(s.text) }) { Icon(Icons.AutoMirrored.Filled.CallMade, contentDescription = stringResource(R.string.search_edit, s.text)) }
                    },
                    modifier = Modifier.clickable { onPick(s.text) },
                )
            }
        }
    }
}

/** One chip that opens a single sheet with every filter; it shows how many are on. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun FilterRow(filters: SearchFilters, onFilters: ((SearchFilters) -> SearchFilters) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val active = listOf(filters.type != SearchType.All, filters.date != SearchDate.Any, filters.duration != SearchDuration.Any, filters.sort != SearchSort.Relevance).count { it }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        FilterChip(
            selected = active > 0,
            onClick = { open = true },
            leadingIcon = { Icon(Icons.Filled.Tune, contentDescription = null) },
            label = { Text(if (active > 0) androidx.compose.ui.res.pluralStringResource(R.plurals.filters_active, active, active) else stringResource(R.string.filters), maxLines = 1) },
        )
    }
    if (open) OutOfPictureInPicture {
        ModalBottomSheet(onDismissRequest = { open = false }) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                FilterGroup(stringResource(R.string.filter_type), SearchType.entries, filters.type, { stringResource(typeLabel(it)) }) { v -> onFilters { it.copy(type = v) } }
                FilterGroup(stringResource(R.string.filter_date), SearchDate.entries, filters.date, { stringResource(dateLabel(it)) }) { v -> onFilters { it.copy(date = v) } }
                FilterGroup(stringResource(R.string.filter_duration), SearchDuration.entries, filters.duration, { stringResource(durationLabel(it)) }) { v -> onFilters { it.copy(duration = v) } }
                FilterGroup(stringResource(R.string.filter_sort), SearchSort.entries, filters.sort, { stringResource(sortLabel(it)) }) { v -> onFilters { it.copy(sort = v) } }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun <T> FilterGroup(title: String, options: List<T>, current: T, name: @Composable (T) -> String, onPick: (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { option -> FilterChip(selected = option == current, onClick = { onPick(option) }, label = { Text(name(option)) }) }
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
