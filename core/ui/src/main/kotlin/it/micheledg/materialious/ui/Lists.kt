package it.micheledg.materialious.ui

import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.Icons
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
    /** What identifies an item, so a page that arrives or an item that goes does not redraw the others. */
    id: ((T) -> Any)? = null,
    /** What the list shows while its first page is on the way. */
    skeleton: @Composable (GridMode) -> Unit = { if (it.rows) RowsSkeleton() else CardsSkeleton(edgeToEdge = it.edgeToEdge) },
    empty: @Composable () -> Unit = { Placeholder(stringResource(R.string.nothing_here)) },
    itemContent: @Composable (T, GridMode) -> Unit,
) {
    val mode = rememberGridMode()
    val refresh = items.loadState.refresh
    val cardPadding = if (mode.rows) 0.dp else 16.dp
    val sidePadding = if (mode.rows || mode.edgeToEdge) 0.dp else 16.dp
    val keys = id?.let { items.stableKeys(it) }
    LazyVerticalGrid(
        state = state,
        columns = mode.cells,
        contentPadding = PaddingValues(horizontal = sidePadding, vertical = vertical),
        horizontalArrangement = Arrangement.spacedBy(cardPadding),
        verticalArrangement = Arrangement.spacedBy(cardPadding),
        modifier = modifier.fillMaxSize(),
    ) {
        header?.invoke(this, mode)
        items(
            count = items.itemCount, key = keys,
            contentType = { i -> items.peek(i)?.let { it::class.simpleName to fullSpan(it) } },
            span = { i -> if (items.peek(i)?.let(fullSpan) == true) GridItemSpan(maxLineSpan) else GridItemSpan(1) },
        ) { i ->
            items[i]?.let { itemContent(it, mode) }
        }
        when {
            refresh is LoadState.Loading && items.itemCount == 0 ->
                item(span = { GridItemSpan(maxLineSpan) }) { skeleton(mode) }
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

/** Asks the app to open its sign-in again; null where nothing can (a test, a screen outside the shell). */
val LocalSignInAgain = androidx.compose.runtime.staticCompositionLocalOf<(() -> Unit)?> { null }

/** A failure: an icon, one line with its reason, and the action that fits (retry, or sign in when the session is gone). */
@Composable
fun Problem(kind: ProblemKind, onRetry: (() -> Unit)?, modifier: Modifier = Modifier) {
    val signIn = LocalSignInAgain.current
    val (icon, text) = when (kind) {
        ProblemKind.Unauthorized -> Icons.Filled.Lock to R.string.error_unauthorized
        ProblemKind.Network -> Icons.Filled.CloudOff to R.string.error_network
        ProblemKind.Server -> Icons.Filled.Dns to R.string.error_server
        ProblemKind.Generic -> Icons.Filled.ErrorOutline to R.string.error_generic
    }
    val action: Pair<Int, () -> Unit>? = when {
        kind == ProblemKind.Unauthorized && signIn != null -> R.string.sign_in_again to signIn
        onRetry != null -> R.string.retry to onRetry
        else -> null
    }
    StateMessage(icon, stringResource(text), modifier, action?.let { (label, click) -> stringResource(label) to click })
}

/** The shape of every empty or failed screen: an icon, one short line, at most one button. */
@Composable
fun StateMessage(icon: ImageVector, text: String, modifier: Modifier = Modifier, action: Pair<String, () -> Unit>? = null) {
    Column(modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        if (action != null) Button(onClick = action.second) { Text(action.first) }
    }
}

/** An empty screen: its icon and one line. */
@Composable
fun Placeholder(text: String, modifier: Modifier = Modifier, icon: ImageVector = Icons.Filled.Inbox) {
    Box(modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { StateMessage(icon, text) }
}

/** A centred spinner for a screen whose first load is running. */
@Composable
fun Loading(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}
