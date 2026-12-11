package it.micheledg.materialious.watch

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink

/** A clock time such as 1:23 or 1:02:03 found in a text: where it sits and the position it names. */
data class Timestamp(val start: Int, val end: Int, val positionMs: Long)

private val CLOCK = Regex("""(?<![\d:])(?:(\d{1,2}):)?([0-5]?\d):([0-5]\d)(?![\d:])""")

/** The clock times in [text], in order. */
fun findTimestamps(text: String): List<Timestamp> = CLOCK.findAll(text).map { m ->
    val hours = m.groupValues[1].toLongOrNull() ?: 0L
    val minutes = m.groupValues[2].toLong()
    val seconds = m.groupValues[3].toLong()
    Timestamp(m.range.first, m.range.last + 1, ((hours * 60 + minutes) * 60 + seconds) * 1000)
}.toList()

/** [text] with each clock time a link that calls [onSeek]; plain text when there is no [onSeek]. */
@Composable
fun rememberTimestampText(text: String, onSeek: ((Long) -> Unit)?): AnnotatedString {
    val color = MaterialTheme.colorScheme.primary
    return remember(text, onSeek != null, color) {
        val found = if (onSeek == null) emptyList() else findTimestamps(text)
        if (found.isEmpty()) AnnotatedString(text) else buildAnnotatedString {
            var at = 0
            for (t in found) {
                append(text.substring(at, t.start))
                withLink(LinkAnnotation.Clickable("t", TextLinkStyles(SpanStyle(color = color, textDecoration = TextDecoration.Underline))) { onSeek?.invoke(t.positionMs) }) {
                    append(text.substring(t.start, t.end))
                }
                at = t.end
            }
            append(text.substring(at))
        }
    }
}
