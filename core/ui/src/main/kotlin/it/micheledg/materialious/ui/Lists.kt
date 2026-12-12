package it.micheledg.materialious.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.window.core.layout.WindowSizeClass

/**
 * Cards at least 300 dp wide, and never fewer than three columns once the grid has 600 dp: a tablet in portrait (about 700 dp
 * of grid) shows three columns, as the YouTube app does, instead of two wide ones.
 */
object VideoGridCells : GridCells {
    override fun androidx.compose.ui.unit.Density.calculateCrossAxisCellSizes(availableSize: Int, spacing: Int): List<Int> {
        val byWidth = ((availableSize + spacing) / (300.dp.roundToPx() + spacing)).coerceAtLeast(1)
        val count = if (availableSize >= 600.dp.roundToPx()) maxOf(byWidth, 3) else byWidth
        val usable = availableSize - spacing * (count - 1)
        val base = usable / count
        val extra = usable % count
        return List(count) { base + if (it < extra) 1 else 0 }
    }
}

/**
 * How a list lays out on this window: one column of rows on a phone, cards in a grid from a medium window up.
 * Text at 150% and above also takes cards, because a row leaves too little width for the words.
 */
data class GridMode(val rows: Boolean, val cells: GridCells, val edgeToEdge: Boolean = false)

@Composable
fun rememberGridMode(): GridMode {
    val sizeClass = currentWindowAdaptiveInfo().windowSizeClass
    val big = LocalDensity.current.fontScale >= 1.5f
    val wide = sizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)
    return remember(wide, big) {
        when {
            wide -> GridMode(rows = false, cells = VideoGridCells)
            big -> GridMode(rows = false, cells = GridCells.Fixed(1), edgeToEdge = true)
            else -> GridMode(rows = true, cells = GridCells.Fixed(1))
        }
    }
}

/** True on a window narrower than a medium one: the single column where video thumbnails run edge to edge. */
@Composable
fun rememberEdgeToEdge(): Boolean =
    !currentWindowAdaptiveInfo().windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)

/**
 * A paged list as a grid that adapts to the window. [header] items come first; an item for which [fullSpan]
 * is true takes a whole row (channel and playlist results). The footer shows the loading and the failing
 * state of the next page; an empty or failed first load takes the whole area.
 */
@Composable
fun <T : Any> PagedGrid(
    items: LazyPagingItems<T>,
    modifier: Modifier = Modifier,
    state: LazyGridState = rememberLazyGridState(),
    /** Space above the first and below the last item; the sides are the grid's own (rows run edge to edge, cards sit in 16 dp). */
    vertical: Dp = 8.dp,
    header: (LazyGridScope.(GridMode) -> Unit)? = null,
    fullSpan: (T) -> Boolean = { false },
    empty: @Composable () -> Unit = { Placeholder(stringResource(R.string.nothing_here)) },
    itemContent: @Composable (T, GridMode) -> Unit,
) {
    val mode = rememberGridMode()
    val refresh = items.loadState.refresh
    val cardPadding = if (mode.rows) 0.dp else 16.dp
    val sidePadding = if (mode.rows || mode.edgeToEdge) 0.dp else 16.dp
    LazyVerticalGrid(
        state = state,
        columns = mode.cells,
        contentPadding = PaddingValues(horizontal = sidePadding, vertical = vertical),
        horizontalArrangement = Arrangement.spacedBy(cardPadding),
        verticalArrangement = Arrangement.spacedBy(cardPadding),
        modifier = modifier.fillMaxSize(),
    ) {
        header?.invoke(this, mode)
        items(count = items.itemCount, span = { i -> if (items.peek(i)?.let(fullSpan) == true) GridItemSpan(maxLineSpan) else GridItemSpan(1) }) { i ->
            items[i]?.let { itemContent(it, mode) }
        }
        when {
            refresh is LoadState.Loading && items.itemCount == 0 ->
                item(span = { GridItemSpan(maxLineSpan) }) { Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
            refresh is LoadState.Error && items.itemCount == 0 ->
                item(span = { GridItemSpan(maxLineSpan) }) { Problem(problemOf(refresh.error), onRetry = { items.retry() }) }
            refresh is LoadState.NotLoading && items.itemCount == 0 && items.loadState.append.endOfPaginationReached ->
                item(span = { GridItemSpan(maxLineSpan) }) { empty() }
            else -> when (val append = items.loadState.append) {
                is LoadState.Loading -> item(span = { GridItemSpan(maxLineSpan) }) { Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(32.dp)) } }
                is LoadState.Error -> item(span = { GridItemSpan(maxLineSpan) }) { Problem(problemOf(append.error), onRetry = { items.retry() }) }
                else -> Unit
            }
        }
    }
}

/** A failure with its reason and a retry button. */
@Composable
fun Problem(kind: ProblemKind, onRetry: (() -> Unit)?, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(
                when (kind) {
                    ProblemKind.Unauthorized -> R.string.error_unauthorized
                    ProblemKind.Network -> R.string.error_network
                    ProblemKind.Generic -> R.string.error_generic
                },
            ),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        if (onRetry != null) Button(onClick = onRetry) { Text(stringResource(R.string.retry)) }
    }
}

@Composable
fun Placeholder(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

/** A centred spinner for a screen whose first load is running. */
@Composable
fun Loading(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}
