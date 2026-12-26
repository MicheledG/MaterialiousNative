package it.micheledg.materialious.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items as rowItems
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import it.micheledg.materialious.R
import it.micheledg.materialious.app.data.FeedError
import it.micheledg.materialious.app.data.FeedState
import it.micheledg.materialious.ui.VideoActions
import it.micheledg.materialious.ui.VideoCard
import it.micheledg.materialious.ui.VideoCardModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedContent(
    state: FeedState,
    cards: List<VideoCardModel>,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    actions: VideoActions,
    modifier: Modifier = Modifier,
    grid: androidx.compose.foundation.lazy.grid.LazyGridState = rememberLazyGridState(),
    filter: FeedFilter = FeedFilter.All,
    filters: List<FeedFilter> = emptyList(),
    onFilter: (FeedFilter) -> Unit = {},
    /** Scrolls with the feed, above the chips: the channel strip of the Subscriptions tab. */
    header: (@Composable () -> Unit)? = null,
    /** Chips drawn in place of [filters]' plain row (Home adds its groups to them). */
    chipRow: (@Composable (edge: Boolean) -> Unit)? = null,
    /** The body of the grid in place of the plain list of [cards] (Home lays its shelves here). */
    body: (androidx.compose.foundation.lazy.grid.LazyGridScope.(edge: Boolean) -> Unit)? = null,
    /** [body] is not ready yet. */
    preparing: Boolean = false,
    /** A chip narrows the list, so an empty one says so. */
    filtered: Boolean = filter != FeedFilter.All,
    /** Offered while there is no video at all; null leaves the button out. */
    onSearch: (() -> Unit)? = null,
    /** The footer after a failed load. */
    onRetry: () -> Unit = onLoadMore,
    /** Near the end, whether or not the feed failed: what does not come from the feed (Home's suggestions). */
    onNearEnd: () -> Unit = {},
) {
    // The grid holds on to its first item by key, so a row that arrives above it (the chips, Continue watching) would open
    // the page already scrolled past that row. A list nobody has moved stays at its top.
    SideEffect {
        if (grid.firstVisibleItemIndex == 0 && grid.firstVisibleItemScrollOffset == 0 && !grid.isScrollInProgress) grid.requestScrollToItem(0)
    }
    PullToRefreshBox(isRefreshing = state.refreshing, onRefresh = onRefresh, modifier = modifier.fillMaxSize()) {
        // A failed page is not asked for again by itself: the footer below does it.
        LaunchedEffect(grid, cards.size, state.loading, state.error) {
            snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last ->
                if (cards.isEmpty() || last < cards.size - 6) return@collect
                if (state.error == null) onLoadMore()
                onNearEnd()
            }
        }
        // On a phone the thumbnails run to the screen edges, as in the YouTube app; wider, they sit in a grid.
        val edge = it.micheledg.materialious.ui.rememberEdgeToEdge()
        val side = if (edge) 0.dp else 16.dp
        LazyVerticalGrid(
            state = grid,
            columns = it.micheledg.materialious.ui.VideoGridCells,
            contentPadding = PaddingValues(start = side, end = side, top = 8.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            header?.let { h -> item(span = { GridItemSpan(maxLineSpan) }, key = "header") { h() } }
            if (chipRow != null) item(span = { GridItemSpan(maxLineSpan) }, key = "filters") { chipRow(edge) }
            else if (filters.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }, key = "filters") {
                LazyRow(contentPadding = PaddingValues(horizontal = if (edge) 16.dp else 0.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rowItems(filters) { f -> FilterChip(selected = f == filter, onClick = { onFilter(f) }, label = { Text(stringResource(f.label), maxLines = 1) }) }
                }
            }
            if (body != null) body(edge) else items(cards, key = { it.videoId }, contentType = { "video" }) { VideoCard(it, actions, edgeToEdge = edge) }
            if (state.error != null) {
                if (cards.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { FeedProblem(state.error, onRetry = onRefresh) }
                else item(span = { GridItemSpan(maxLineSpan) }, key = "more-failed") {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) } }
                }
            } else if (cards.isEmpty() && (preparing || state.loading || state.refreshing || state.videos.isEmpty() && !state.endReached && filter == FeedFilter.All)) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "skeleton") { it.micheledg.materialious.ui.CardsSkeleton(edgeToEdge = edge) }
            } else if (state.loading) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(32.dp)) }
                }
            } else if (cards.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    val narrowed = filtered && state.videos.isNotEmpty()
                    // Nothing at all to show, as for an account that follows no one yet: the way on is the search.
                    val search = stringResource(R.string.tab_search)
                    val message = if (narrowed) R.string.feed_empty_filter else if (state.videos.isEmpty()) R.string.feed_none else R.string.feed_empty
                    it.micheledg.materialious.ui.StateMessage(
                        Icons.Filled.Subscriptions, stringResource(message),
                        Modifier.padding(24.dp), action = onSearch?.takeIf { state.videos.isEmpty() }?.let { search to it },
                    )
                }
            }
        }
    }
}

@Composable
internal fun FeedProblem(error: FeedError, onRetry: () -> Unit) {
    when (error) {
        FeedError.Unauthorized -> it.micheledg.materialious.ui.Problem(it.micheledg.materialious.ui.ProblemKind.Unauthorized, onRetry)
        FeedError.Network -> it.micheledg.materialious.ui.Problem(it.micheledg.materialious.ui.ProblemKind.Network, onRetry)
        FeedError.Server -> it.micheledg.materialious.ui.Problem(it.micheledg.materialious.ui.ProblemKind.Server, onRetry)
    }
}
