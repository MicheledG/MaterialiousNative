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
import androidx.compose.ui.unit.sp
import it.micheledg.materialious.player.CaptionStyle

/** The text size for a [CaptionStyle.size]: the web's default of 3 is 16 sp, the rest scale with it. */
internal fun captionSp(size: Double): Float = (16.0 * size / 3.0).toFloat().coerceIn(8f, 40f)

/** The caption lines for the current position, as YouTube draws them: white on a box, bottom centre, sized and shaded by [style]. */
@Composable
fun CaptionOverlay(lines: List<String>, modifier: Modifier = Modifier, style: CaptionStyle = CaptionStyle()) {
    if (lines.isEmpty()) return
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        for (line in lines) {
            Surface(color = Color.Black.copy(alpha = style.background.toFloat().coerceIn(0f, 1f)), contentColor = Color.White, modifier = Modifier.padding(vertical = 1.dp)) {
                Text(
                    text = line,
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = captionSp(style.size).sp, lineHeight = (captionSp(style.size) * 1.5f).sp),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
    }
}
