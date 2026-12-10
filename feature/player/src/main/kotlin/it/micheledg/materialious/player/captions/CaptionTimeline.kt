package it.micheledg.materialious.player.captions

/**
 * What to draw at a given time. Automatic captions roll like YouTube's: words appear as they are
 * spoken, at most [maxLines] lines show, and the oldest scrolls off when a new line starts.
 * Uploaded captions show each cue whole for its duration.
 */
class CaptionTimeline(
    events: List<CaptionEvent>,
    private val maxLines: Int = 2,
    private val maxCharsPerLine: Int = 42,
    /** A silence this long starts a fresh paragraph: the previous line is no longer shown beside it. */
    private val paragraphGapMs: Long = 2_500,
    /** How long the last word stays up after it ended. */
    private val holdMs: Long = 400,
) {
    private class Word(val startMs: Long, var endMs: Long, val text: String, val line: Int)

    private val rolling = events.any { it.hasWordTimings }
    private val words = ArrayList<Word>()
    private val lineText = ArrayList<MutableList<Word>>()
    private val paragraphStart = ArrayList<Boolean>()
    private val cues: List<CaptionEvent> = if (rolling) emptyList() else events.filter { e -> e.segments.any { it.text.isNotBlank() } }.sortedBy { it.startMs }

    init {
        if (rolling) layout(events.sortedBy { it.startMs })
    }

    private fun layout(events: List<CaptionEvent>) {
        var line = -1
        var chars = 0
        var lastEnd = Long.MIN_VALUE
        fun newLine(paragraph: Boolean) {
            line++
            chars = 0
            lineText.add(ArrayList())
            paragraphStart.add(paragraph)
        }
        for (event in events) {
            val segs = event.segments
            for ((i, seg) in segs.withIndex()) {
                val parts = seg.text.split('\n')
                for ((p, part) in parts.withIndex()) {
                    if (p > 0 && line >= 0) { chars = maxCharsPerLine }
                    val clean = part.trim()
                    if (clean.isEmpty()) continue
                    val next = segs.drop(i + 1).firstOrNull { it.startMs > seg.startMs }
                    val end = minOf(event.endMs.takeIf { it > seg.startMs } ?: Long.MAX_VALUE, next?.startMs ?: Long.MAX_VALUE).let { if (it == Long.MAX_VALUE) seg.startMs + 1_000 else it }
                    val gap = line < 0 || seg.startMs - lastEnd > paragraphGapMs
                    if (line < 0 || gap || (chars > 0 && chars + 1 + clean.length > maxCharsPerLine)) newLine(gap)
                    val w = Word(seg.startMs, end, clean, line)
                    words.add(w)
                    lineText[line].add(w)
                    chars += if (chars == 0) clean.length else clean.length + 1
                    lastEnd = end
                }
            }
        }
        // Words arrive in event order; a later event may begin before a long last word of the earlier one ends.
        for (w in words) w.endMs = maxOf(w.endMs, w.startMs + 1)
    }

    /** The lines to draw at [positionMs]; empty when nothing is being said. */
    fun linesAt(positionMs: Long): List<String> = if (rolling) rollingAt(positionMs) else cueAt(positionMs)

    private fun cueAt(t: Long): List<String> {
        val active = cues.lastOrNull { t >= it.startMs && t < it.endMs } ?: return emptyList()
        return active.segments.joinToString("") { it.text }.split('\n').map { it.trim() }.filter { it.isNotEmpty() }.takeLast(maxLines)
    }

    private fun rollingAt(t: Long): List<String> {
        var lo = 0
        var hi = words.size - 1
        var idx = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (words[mid].startMs <= t) { idx = mid; lo = mid + 1 } else hi = mid - 1
        }
        if (idx < 0) return emptyList()
        val last = words[idx]
        if (t > last.endMs + holdMs) return emptyList()
        val current = last.line
        val first = if (paragraphStart[current]) current else maxOf(0, current - (maxLines - 1))
        return (first..current).mapNotNull { l ->
            val visible = lineText[l].filter { it.startMs <= t }
            if (visible.isEmpty()) null else visible.joinToString(" ") { it.text }
        }
    }

    val isEmpty: Boolean get() = if (rolling) words.isEmpty() else cues.isEmpty()
}
