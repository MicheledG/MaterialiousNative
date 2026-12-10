package it.micheledg.materialious.app.ui

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedContent(
    state: FeedState,
    cards: List<VideoCardModel>,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
    grid: androidx.compose.foundation.lazy.grid.LazyGridState = rememberLazyGridState(),
) {
    PullToRefreshBox(isRefreshing = state.refreshing, onRefresh = onRefresh, modifier = modifier.fillMaxSize()) {
        LaunchedEffect(grid, cards.size) {
            snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last ->
                if (cards.isNotEmpty() && last >= cards.size - 6) onLoadMore()
            }
        }
        LazyVerticalGrid(
            state = grid,
            columns = GridCells.Adaptive(300.dp),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(cards, key = { it.videoId }) { VideoCard(it, onOpen) }
            if (state.error != null) {
                item(span = { GridItemSpan(maxLineSpan) }) { FeedProblem(state.error, onRetry = onRefresh) }
            } else if (state.loading) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(32.dp)) }
                }
            } else if (cards.isEmpty() && !state.refreshing && state.endReached) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(stringResource(R.string.feed_empty), modifier = Modifier.fillMaxWidth().padding(32.dp), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

@Composable
private fun FeedProblem(error: FeedError, onRetry: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(
                when (error) {
                    FeedError.NotLinked -> R.string.feed_not_linked
                    FeedError.Unauthorized -> R.string.feed_unauthorized
                    FeedError.Network -> R.string.feed_network
                },
            ),
            style = MaterialTheme.typography.bodyLarge,
        )
        if (error != FeedError.NotLinked) Button(onClick = onRetry) { Text(stringResource(R.string.retry)) }
    }
}

@Composable
fun VideoCard(model: VideoCardModel, onOpen: (String) -> Unit) {
    val open = stringResource(R.string.open_video, model.title)
    Card(onClick = { onOpen(model.videoId) }, modifier = Modifier.fillMaxWidth().semantics { contentDescription = open }) {
        Box {
            AsyncImage(
                model = model.thumbnailUrl,
                contentDescription = null,
                placeholder = ColorPainter(MaterialTheme.colorScheme.surfaceVariant),
                error = ColorPainter(MaterialTheme.colorScheme.surfaceVariant),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
            )
            val badge = when {
                model.live -> stringResource(R.string.live_now)
                model.upcoming -> stringResource(R.string.upcoming)
                else -> model.duration
            }
            if (badge != null) {
                Surface(
                    modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp),
                    shape = MaterialTheme.shapes.extraSmall,
                    color = if (model.live) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.scrim.copy(alpha = 0.8f),
                    contentColor = if (model.live) MaterialTheme.colorScheme.onError else Color.White,
                ) { Text(badge, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall) }
            }
        }
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (model.avatarUrl != null) {
                AsyncImage(
                    model = model.avatarUrl,
                    contentDescription = null,
                    placeholder = ColorPainter(MaterialTheme.colorScheme.surfaceVariant),
                    error = ColorPainter(MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.size(36.dp).clip(CircleShape),
                )
            }
            Column(Modifier.weight(1f)) {
                Text(model.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(model.channel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val views = model.viewsCompact?.let { stringResource(R.string.views_count, it) }
                val meta = listOfNotNull(views, model.published.takeIf { it.isNotBlank() }).joinToString(" · ")
                if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
