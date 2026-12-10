package it.micheledg.materialious.player.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** The caption lines for the current position, as YouTube draws them: white on a dark box, bottom centre. */
@Composable
fun CaptionOverlay(lines: List<String>, modifier: Modifier = Modifier) {
    if (lines.isEmpty()) return
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        for (line in lines) {
            Surface(color = Color.Black.copy(alpha = 0.75f), contentColor = Color.White, modifier = Modifier.padding(vertical = 1.dp)) {
                Text(
                    text = line,
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
    }
}
