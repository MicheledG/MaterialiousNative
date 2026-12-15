package it.micheledg.materialious.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import it.micheledg.materialious.player.EndSuggestion
import it.micheledg.materialious.player.EndSuggestions
import it.micheledg.materialious.player.R

/** Over the finished video: a two by two grid of suggestions, each a picture with its title, and Replay in the middle. */
@Composable
internal fun EndScreen(suggestions: EndSuggestions, onReplay: () -> Unit, modifier: Modifier = Modifier) {
    val rows = suggestions.items.take(4).chunked(2)
    Box(modifier.background(Color.Black.copy(alpha = 0.88f)).testTag("end-screen")) {
        Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            rows.forEachIndexed { r, row ->
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { s -> Tile(s, suggestions, titleAtTop = r == 0, Modifier.weight(1f)) }
                    if (row.size == 1) Box(Modifier.weight(1f))
                }
            }
        }
        FilledTonalIconButton(onClick = onReplay, modifier = Modifier.align(Alignment.Center).size(56.dp).testTag("end-replay")) {
            Icon(Icons.Filled.Replay, contentDescription = stringResource(R.string.replay), modifier = Modifier.size(28.dp))
        }
    }
}

/** The title sits on the outer edge (top row up, bottom row down), clear of the Replay button in the middle. */
@Composable
private fun Tile(s: EndSuggestion, suggestions: EndSuggestions, titleAtTop: Boolean, modifier: Modifier) {
    val label = if (s.author.isBlank()) s.title else "${s.title}, ${s.author}"
    Box(
        modifier.fillMaxSize().clip(MaterialTheme.shapes.small).clickable { suggestions.onOpen(s.videoId) }.semantics { contentDescription = label }.testTag("end-tile-${s.videoId}"),
    ) {
        suggestions.thumbnail(s.thumbnailUrl, Modifier.fillMaxSize())
        val edge = Alignment.TopStart.takeIf { titleAtTop } ?: Alignment.BottomStart
        val shade = Color.Black.copy(alpha = 0.85f)
        Box(Modifier.fillMaxSize().background(if (titleAtTop) Brush.verticalGradient(0f to shade, 0.55f to Color.Transparent) else Brush.verticalGradient(0.45f to Color.Transparent, 1f to shade)))
        Text(
            s.title, color = Color.White, style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(edge).padding(8.dp),
        )
    }
}
