package it.micheledg.materialious.player.captions

/** One word of caption text with the time it is spoken; [breakBefore] forces a new line (a source line break or a speaker change). */
internal class CaptionWord(val startMs: Long, var endMs: Long, val text: String, val breakBefore: Boolean)

/**
 * Turns timed text segments into words the way YouTube shows them. ASR segments carry their own
 * leading space (` is`), punctuation arrives as separate segments (`,` `.`) and apostrophes split
 * words (`don` `'t`), so words are joined by the spaces the source states, never by a blind
 * separator. `>>` (a speaker change) starts a new line and is kept.
 */
internal object CaptionText {
    private const val CLOSING = ",.!?:;…%)]}»”’'"
    private const val OPENING = "([{«“¿¡"
    private const val APOSTROPHES = "'’"
    private val speaker = Regex("^(&gt;|>){2}")

    fun isPunctuationOnly(text: String): Boolean = text.none { it.isLetterOrDigit() }

    /** Words of [events]; events with word timings keep them, others are spread over their duration when [spreadCues]. */
    fun words(events: List<CaptionEvent>, spreadCues: Boolean): List<CaptionWord> {
        val out = ArrayList<CaptionWord>()
        var pendingBreak = false
        for (event in events.sortedBy { it.startMs }) {
            val timed = event.hasWordTimings
            if (!timed && !spreadCues) continue
            var firstSeg = true
            if (timed) {
                val segs = event.segments
                for ((i, seg) in segs.withIndex()) {
                    val next = segs.drop(i + 1).firstOrNull { it.startMs > seg.startMs }
                    val end = minOf(next?.startMs ?: Long.MAX_VALUE, event.endMs.takeIf { it > seg.startMs } ?: Long.MAX_VALUE)
                        .let { if (it == Long.MAX_VALUE) seg.startMs + 1_000 else it }
                    pendingBreak = add(out, seg.text, seg.startMs, end, firstSeg, pendingBreak)
                    firstSeg = false
                }
            } else {
                val text = event.segments.joinToString("") { it.text }
                if (text.isBlank()) {
                    // A bare line break between two lines of speech.
                    if (text.contains('\n')) pendingBreak = true
                } else {
                    val added = spread(out, text, event.startMs, maxOf(event.endMs, event.startMs + 1), pendingBreak)
                    if (added) pendingBreak = false
                }
            }
        }
        for (w in out) w.endMs = maxOf(w.endMs, w.startMs + 1)
        return out
    }

    /** Adds the words of one segment; returns the pending line break state. */
    private fun add(out: MutableList<CaptionWord>, raw: String, start: Long, end: Long, firstSeg: Boolean, pendingBreakIn: Boolean): Boolean {
        var pendingBreak = pendingBreakIn
        // A line break inside a segment separates its parts.
        val parts = raw.split('\n')
        for ((p, part) in parts.withIndex()) {
            if (p > 0) pendingBreak = true
            val clean = part.replace(Regex("\\s+"), " ")
            val text = clean.trim()
            if (text.isEmpty()) continue
            val leadingSpace = clean.first() == ' '
            val prev = out.lastOrNull()
            val isSpeaker = speaker.containsMatchIn(text)
            val glue = prev != null && !pendingBreak && !isSpeaker && (
                isPunctuationOnly(text) && !text.startsWith(">") ||
                    (!leadingSpace && (text[0] in CLOSING || prev.text.last() in OPENING || prev.text.last() in APOSTROPHES))
                )
            if (glue) {
                out[out.size - 1] = CaptionWord(prev.startMs, maxOf(prev.endMs, end), prev.text + text, prev.breakBefore)
            } else if (isPunctuationOnly(text) && !isSpeaker && prev == null) {
                // A lone mark with nothing before it: nothing to show.
            } else {
                out.add(CaptionWord(start, end, if (isSpeaker) text.replace("&gt;", ">") else text, pendingBreak || isSpeaker))
                pendingBreak = false
            }
        }
        return pendingBreak
    }

    /** Spreads the words of a cue over [startMs]..[endMs] by their length. */
    private fun spread(out: MutableList<CaptionWord>, text: String, startMs: Long, endMs: Long, breakFirst: Boolean): Boolean {
        val lines = text.split('\n')
        val flat = lines.flatMapIndexed { li, line -> line.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.mapIndexed { wi, w -> w to (li > 0 && wi == 0) } }
        if (flat.isEmpty()) return false
        if (flat.all { isPunctuationOnly(it.first) && !speaker.containsMatchIn(it.first) }) {
            // Only marks: glued to the word before them, or nothing to show.
            val prev = out.lastOrNull() ?: return false
            out[out.size - 1] = CaptionWord(prev.startMs, maxOf(prev.endMs, endMs), prev.text + flat.joinToString("") { it.first }, prev.breakBefore)
            return true
        }
        val total = flat.sumOf { it.first.length + 1 }.toDouble()
        var acc = 0
        var first = true
        for ((w, brk) in flat) {
            val s = startMs + ((endMs - startMs) * acc / total).toLong()
            acc += w.length + 1
            val e = startMs + ((endMs - startMs) * acc / total).toLong()
            val isSpeaker = speaker.containsMatchIn(w)
            val prev = out.lastOrNull()
            if (prev != null && isPunctuationOnly(w) && !isSpeaker) {
                out[out.size - 1] = CaptionWord(prev.startMs, e, prev.text + w, prev.breakBefore)
            } else {
                out.add(CaptionWord(s, e, w, brk || isSpeaker || (first && breakFirst)))
            }
            first = false
        }
        return true
    }

    /** Wraps [text] (newlines kept) into lines of at most [maxChars]; a longer word gets its own line. */
    fun wrap(text: String, maxChars: Int): List<String> {
        val result = ArrayList<String>()
        for (paragraph in text.split('\n')) {
            val words = paragraph.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            val sb = StringBuilder()
            for (w in words) {
                if (sb.isNotEmpty() && sb.length + 1 + w.length > maxChars) { result.add(sb.toString()); sb.clear() }
                if (sb.isNotEmpty()) sb.append(' ')
                sb.append(w)
            }
            if (sb.isNotEmpty()) result.add(sb.toString())
        }
        return result
    }
}
