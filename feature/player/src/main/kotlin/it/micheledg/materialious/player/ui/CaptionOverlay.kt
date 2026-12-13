package it.micheledg.materialious.player.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.micheledg.materialious.player.CaptionStyle
import it.micheledg.materialious.player.captions.CaptionTimeline

/**
 * The caption text size in dp for a player [heightDp] tall, like the official YouTube app: a fraction of the video's height, so
 * it follows the video (portrait, full screen) and never the system font scale. [size] is the web's `fontSize` (3 is the default
 * and the YouTube look, the rest scale with it).
 */
internal fun captionFontDp(heightDp: Float, size: Double, fullscreen: Boolean = false): Float =
    (heightDp * (if (fullscreen) CAPTION_FULLSCREEN_FRACTION else CAPTION_FRACTION) * (size / 3.0).toFloat()).coerceIn(9f, 40f)

/** Share of the video's height: measured on the official app, 27 px of text over a 504 px tall portrait video. */
private const val CAPTION_FRACTION = 0.053f
private const val CAPTION_FULLSCREEN_FRACTION = 0.05f

/** Gap between the last line and the bottom edge of the video, as a share of its height (the official app's, measured). */
private const val CAPTION_BOTTOM_FRACTION = 0.085f

/** A line box is 1.47 em tall, the official app's; the boxes of two lines touch. */
private val CAPTION_LINE_HEIGHT: TextUnit = 1.47.em
private const val CAPTION_PAD_EM = 0.37f

/** The box colour at [alpha]: the official app's near black, not pure black. */
private val CAPTION_BOX = Color(0xFF080808)

/**
 * Characters that fit one caption line in a box [boxWidthPx] wide with text of [fontPx]: the average
 * glyph is about 0.55 em wide, 0.6 is used so a line never overflows and never wraps. Same bounds as the web's.
 */
internal fun captionCharsPerLine(boxWidthPx: Float, fontPx: Float): Int {
    if (!(boxWidthPx > 0f) || !(fontPx > 0f)) return 32
    return (boxWidthPx / (fontPx * 0.6f)).toInt().coerceIn(14, 56)
}

/**
 * The captions of [timeline] at [positionMs] in the area of the video, drawn like the official app: text a fraction of the
 * video's height, bottom centre, [raise] above the usual place while the controls are on screen. The system font scale does
 * not apply.
 */
@Composable
fun CaptionLayer(
    timeline: CaptionTimeline?,
    positionMs: Long,
    modifier: Modifier = Modifier,
    style: CaptionStyle = CaptionStyle(),
    fullscreen: Boolean = false,
    raise: Dp = 0.dp,
) {
    if (timeline == null) return
    BoxWithConstraints(modifier) {
        val system = LocalDensity.current
        val density = Density(system.density, 1f)
        val fontDp = captionFontDp(maxHeight.value, style.size, fullscreen)
        val maxChars = remember(maxWidth, fontDp, system.density) {
            with(density) { captionCharsPerLine((maxWidth * 0.9f - (fontDp * CAPTION_PAD_EM * 2).dp).toPx(), fontDp.dp.toPx()) }
        }
        CompositionLocalProvider(LocalDensity provides density) {
            CaptionOverlay(
                timeline.linesAt(positionMs, maxChars),
                Modifier.align(Alignment.BottomCenter).padding(bottom = maxHeight * CAPTION_BOTTOM_FRACTION + raise),
                style, fullscreen, fontDp,
            )
        }
    }
}

/**
 * The caption lines as YouTube draws them: white on a rounded translucent box per line (each box as wide as its own text), the
 * lines of a cue start-aligned in a block that sits at the bottom centre. A line never wraps; the caller sizes the lines.
 * [fontDp] is the text size; the density in scope must not scale text.
 */
@Composable
fun CaptionOverlay(lines: List<String>, modifier: Modifier = Modifier, style: CaptionStyle = CaptionStyle(), fullscreen: Boolean = false, fontDp: Float = captionFontDp(225f, style.size, fullscreen)) {
    if (lines.isEmpty()) return
    Column(modifier = modifier, horizontalAlignment = Alignment.Start) {
        for (line in lines.take(2)) {
            Surface(color = CAPTION_BOX.copy(alpha = style.background.toFloat().coerceIn(0f, 1f)), contentColor = Color.White, shape = RoundedCornerShape(3.dp)) {
                Text(
                    text = line,
                    style = TextStyle(
                        fontSize = fontDp.sp,
                        lineHeight = CAPTION_LINE_HEIGHT,
                        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
                    ),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier.padding(horizontal = (fontDp * CAPTION_PAD_EM).dp),
                )
            }
        }
    }
}
