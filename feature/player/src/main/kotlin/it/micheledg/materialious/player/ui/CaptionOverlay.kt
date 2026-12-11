package it.micheledg.materialious.player.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.micheledg.materialious.player.CaptionStyle
import it.micheledg.materialious.player.captions.CaptionTimeline

/**
 * The text size for a [CaptionStyle.size]: the web's default of 3 is 12.8 sp (20 percent under the web's 16), the rest scale
 * with it, like the official YouTube app. Full screen in landscape is a quarter larger.
 */
internal fun captionSp(size: Double, fullscreen: Boolean = false): Float =
    (CAPTION_BASE_SP * size / 3.0 * (if (fullscreen) 1.25 else 1.0)).toFloat().coerceIn(8f, 40f)

private const val CAPTION_BASE_SP = 12.8

/**
 * Characters that fit one caption line in a box [boxWidthPx] wide with text of [fontPx]: the average
 * glyph is about 0.55 em wide, 0.6 is used so a line never overflows and never wraps. Same bounds as the web's.
 */
internal fun captionCharsPerLine(boxWidthPx: Float, fontPx: Float): Int {
    if (!(boxWidthPx > 0f) || !(fontPx > 0f)) return 32
    return (boxWidthPx / (fontPx * 0.6f)).toInt().coerceIn(14, 56)
}

/** The captions of [timeline] at [positionMs], with the line length chosen from the width available and the text size. */
@Composable
fun CaptionLayer(timeline: CaptionTimeline?, positionMs: Long, modifier: Modifier = Modifier, style: CaptionStyle = CaptionStyle(), fullscreen: Boolean = false) {
    if (timeline == null) return
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val sp = captionSp(style.size, fullscreen)
        val maxChars = remember(maxWidth, sp, density.fontScale, density.density) {
            // The text sits in a box with 6 dp of padding each side.
            with(density) { captionCharsPerLine((maxWidth - 12.dp).toPx(), sp.sp.toPx()) }
        }
        CaptionOverlay(timeline.linesAt(positionMs, maxChars), Modifier.align(Alignment.BottomCenter), style, fullscreen)
    }
}

/**
 * The caption lines as YouTube draws them: white on a box per line (each box as wide as its own
 * text), bottom centre, sized and shaded by [style]. A line never wraps; the caller sizes the lines.
 */
@Composable
fun CaptionOverlay(lines: List<String>, modifier: Modifier = Modifier, style: CaptionStyle = CaptionStyle(), fullscreen: Boolean = false) {
    if (lines.isEmpty()) return
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        for (line in lines.take(2)) {
            Surface(color = Color.Black.copy(alpha = style.background.toFloat().coerceIn(0f, 1f)), contentColor = Color.White) {
                Text(
                    text = line,
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = captionSp(style.size, fullscreen).sp, lineHeight = (captionSp(style.size, fullscreen) * 1.35f).sp),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                )
            }
        }
    }
}
