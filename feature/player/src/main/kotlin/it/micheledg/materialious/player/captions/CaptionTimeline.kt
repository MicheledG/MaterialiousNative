package it.micheledg.materialious.player.captions

/**
 * What to draw at a given time. Automatic captions roll like YouTube's: words appear as they are
 * spoken, never more than [maxLines] lines show, and the oldest scrolls off when a new line starts.
 * Uploaded captions show each cue whole, paged by [maxLines] when it is longer. A line is at most
 * `maxChars` characters, which the screen derives from the caption box width and the text size.
 * [rollCues] makes cues without word timings (a machine translation) roll too, spread over their duration.
 */
class CaptionTimeline(
    private val events: List<CaptionEvent>,
    private val maxLines: Int = 2,
    private val maxCharsPerLine: Int = 42,
    /** A silence this long starts a fresh paragraph: the previous line is no longer shown beside it. */
    private val paragraphGapMs: Long = 2_500,
    /** How long a line stays up after its last word started. */
    private val holdMs: Long = 1_600,
    rollCues: Boolean = false,
) {
    private val rolling = rollCues || events.any { it.hasWordTimings }
    private val words: List<CaptionWord> = if (rolling) CaptionText.words(events, spreadCues = true) else emptyList()
    private val cues: List<CaptionEvent> = if (rolling) emptyList() else
        events.filter { e -> e.segments.any { !CaptionText.isPunctuationOnly(it.text) } }.sortedBy { it.startMs }

    private class Layout(val lineOf: IntArray, val lines: List<List<Int>>, val paragraphStart: List<Boolean>)

    private val layouts = HashMap<Int, Layout>()

    private fun layout(maxChars: Int): Layout = layouts.getOrPut(maxChars) {
        val lineOf = IntArray(words.size)
        val lines = ArrayList<MutableList<Int>>()
        val paragraph = ArrayList<Boolean>()
        var chars = 0
        var lastEnd = Long.MIN_VALUE
        for ((i, w) in words.withIndex()) {
            val gap = lines.isEmpty() || w.startMs - lastEnd > paragraphGapMs
            if (lines.isEmpty() || gap || w.breakBefore || (chars > 0 && chars + 1 + w.text.length > maxChars)) {
                lines.add(ArrayList()); paragraph.add(gap); chars = 0
            }
            lineOf[i] = lines.size - 1
            lines.last().add(i)
            chars += if (chars == 0) w.text.length else w.text.length + 1
            lastEnd = w.endMs
        }
        Layout(lineOf, lines, paragraph)
    }

    /** The lines to draw at [positionMs] (at most [maxLines], each at most [maxChars] long); empty when nothing is being said. */
    fun linesAt(positionMs: Long, maxChars: Int = maxCharsPerLine): List<String> =
        (if (rolling) rollingAt(positionMs, maxChars) else cueAt(positionMs, maxChars)).take(maxLines)

    private fun cueAt(t: Long, maxChars: Int): List<String> {
        val cue = cues.lastOrNull { t >= it.startMs && t < it.endMs } ?: return emptyList()
        val lines = CaptionText.wrap(cue.segments.joinToString("") { it.text }, maxChars)
        if (lines.size <= maxLines) return lines
        val pages = lines.chunked(maxLines)
        val fraction = (t - cue.startMs).toDouble() / (cue.endMs - cue.startMs).coerceAtLeast(1)
        return pages[(fraction * pages.size).toInt().coerceIn(0, pages.size - 1)]
    }

    private fun rollingAt(t: Long, maxChars: Int): List<String> {
        var lo = 0
        var hi = words.size - 1
        var idx = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (words[mid].startMs <= t) { idx = mid; lo = mid + 1 } else hi = mid - 1
        }
        if (idx < 0) return emptyList()
        val layout = layout(maxChars)
        val current = layout.lineOf[idx]
        val lastOfLine = words[layout.lines[current].last()]
        if (t > lastOfLine.startMs + holdMs) return emptyList()
        val first = if (layout.paragraphStart[current]) current else maxOf(0, current - (maxLines - 1))
        return (first..current).mapNotNull { l ->
            val visible = layout.lines[l].filter { words[it].startMs <= t }
            if (visible.isEmpty()) null else visible.joinToString(" ") { words[it].text }
        }
    }

    val isEmpty: Boolean get() = if (rolling) words.isEmpty() else cues.isEmpty()
}
