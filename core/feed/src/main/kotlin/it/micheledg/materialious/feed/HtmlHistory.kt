package it.micheledg.materialious.feed

import java.io.Reader
import java.time.LocalDate

enum class SkipReason { Ad, Music, Post, Removed, Shorts, Invalid, Other }

data class HistoryParse(
    val watch: List<HistoryEntry>,
    val searches: List<SearchEntry>,
    val skipped: Map<SkipReason, Int>,
) {
    companion object { val EMPTY = HistoryParse(emptyList(), emptyList(), emptyMap()) }
}

data class SearchEntry(val query: String, val at: Long)

/**
 * Streaming reader for the HTML flavour of Takeout history files. Text is cut into one block per
 * `outer-cell` as it arrives; each block is parsed alone and nothing else is kept: no DOM and no regex over the
 * whole document.
 */
object HtmlHistory {
    private val WATCH_URL = Regex("[?&]v=([\\w-]{11})(?:[&#]|\\z)")
    private val CHANNEL_URL = Regex("/channel/(UC[\\w-]{22})")
    private val LINK = Regex("<a href=\"([^\"]*)\">([^<]*)</a>")
    private val HEADER = Regex("mdl-typography--title\">([^<]*)<")
    private val ENTITY = Regex("&(#x[0-9a-f]+|#\\d+|[a-z]+);", RegexOption.IGNORE_CASE)
    private val HTTP = Regex("^https?://")

    private val NAMED = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'",
        "nbsp" to " ", "emsp" to " ", "ensp" to " ", "thinsp" to " ",
    )

    fun decodeEntities(s: String): String {
        if ('&' !in s) return s
        return ENTITY.replace(s) { m ->
            val e = m.groupValues[1]
            if (e[0] == '#') {
                val code = (if (e[1] == 'x' || e[1] == 'X') e.substring(2).toIntOrNull(16) else e.substring(1).toIntOrNull(10)) ?: -1
                if (code in 1..0x10ffff) String(Character.toChars(code)) else m.value
            } else NAMED[e.lowercase(java.util.Locale.ROOT)] ?: m.value
        }
    }

    // ---- verbs ----

    private val WATCH_VERBS = listOf("hai guardato", "watched", "has visto", "has mirado", "vous avez regarde", "angesehen", "ha guardato", "viewed", "visto")
    private val SEARCH_VERBS = listOf("hai cercato", "searched for", "has buscado", "vous avez recherche", "gesucht")

    enum class Lead { Watch, Search }

    fun leadVerb(text: String): Lead? {
        val t = Topics.fold(text).trim()
        for (v in SEARCH_VERBS) if (t.startsWith(v) || t.endsWith(v)) return Lead.Search
        for (v in WATCH_VERBS) if (t.startsWith(v) || t.endsWith(v)) return Lead.Watch
        return null
    }

    /** Removes a known verb in front of (or, in German, after) a title. */
    fun stripVerb(title: String): String {
        val f = Topics.fold(title)
        for (v in WATCH_VERBS) {
            if (f.startsWith("$v ")) return title.substring(minOf(v.length + 1, title.length)).trim()
            if (f.endsWith(" $v")) return title.substring(0, maxOf(0, title.length - v.length - 1)).trim()
        }
        return title
    }

    // ---- dates ----

    private val MONTHS: Map<String, Int> = mapOf(
        "jan" to 1, "gen" to 1, "ene" to 1, "feb" to 2, "fev" to 2, "mar" to 3, "apr" to 4, "avr" to 4, "abr" to 4,
        "may" to 5, "mag" to 5, "mai" to 5, "jun" to 6, "giu" to 6, "juin" to 6, "jul" to 7, "lug" to 7, "juil" to 7,
        "aug" to 8, "ago" to 8, "aou" to 8, "sep" to 9, "set" to 9, "oct" to 10, "ott" to 10, "okt" to 10,
        "nov" to 11, "dec" to 12, "dic" to 12, "dez" to 12,
    )

    /** Offsets in minutes. Unknown abbreviations are read as UTC. */
    private val ZONES: Map<String, Int> = mapOf(
        "utc" to 0, "gmt" to 0, "z" to 0, "wet" to 0, "west" to 60, "bst" to 60, "cet" to 60, "cest" to 120,
        "mez" to 60, "mesz" to 120, "eet" to 120, "eest" to 180, "msk" to 180, "ist" to 330, "jst" to 540, "kst" to 540,
        "aest" to 600, "aedt" to 660, "est" to -300, "edt" to -240, "cst" to -360, "cdt" to -300, "mst" to -420,
        "mdt" to -360, "pst" to -480, "pdt" to -420, "akst" to -540, "akdt" to -480, "hst" to -600,
    )

    private val TIME = Regex("(\\d{1,2}):(\\d{2})(?::(\\d{2}))?\\s*(am|pm)?")
    private val YEAR = Regex("\\b(\\d{4})\\b")
    private val ALPHA = Regex("[a-z]+")
    private val DAY = Regex("\\b(\\d{1,2})\\b")
    private val ZONE = Regex("^\\s*([a-z]{1,5})?\\s*(?:([+-])(\\d{1,2})(?::?(\\d{2}))?)?")

    private fun monthOf(word: String): Int? {
        if (word.length < 3) return null
        return MONTHS[word] ?: MONTHS[word.take(4)] ?: MONTHS[word.take(3)]
    }

    /** "13 dic 2026, 20:16:28 CET", "Dec 13, 2026, 8:16:28 PM PST", "13. Dez. 2026, 20:16:28 MEZ"; ms since epoch or null. */
    fun parseDate(text: String): Long? {
        val s = Topics.fold(decodeEntities(text)).replace(' ', ' ').replace(' ', ' ')
        val t = TIME.find(s) ?: return null
        val before = s.substring(0, t.range.first)
        val after = s.substring(t.range.last + 1)
        val year = YEAR.find(before) ?: return null
        var month: Int? = null
        for (w in ALPHA.findAll(before)) {
            month = monthOf(w.value)
            if (month != null) break
        }
        val day = DAY.find(before.replaceFirst(year.value, " "))
        if (month == null || day == null) return null
        var hour = t.groupValues[1].toInt()
        val ap = t.groupValues[4]
        if (ap == "pm" && hour < 12) hour += 12
        if (ap == "am" && hour == 12) hour = 0
        var offset = 0
        val z = ZONE.find(after)
        if (z != null) {
            val abbr = z.groupValues[1]
            if (abbr.isNotEmpty() && ZONES[abbr] != null) offset = ZONES.getValue(abbr)
            if (z.groupValues[2].isNotEmpty()) {
                val mins = z.groupValues[3].toInt() * 60 + (z.groupValues[4].takeIf { it.isNotEmpty() }?.toInt() ?: 0)
                offset = if (z.groupValues[2] == "-") -mins else mins
            }
        }
        val days = LocalDate.of(year.groupValues[1].toInt(), month, 1).toEpochDay() + (day.groupValues[1].toInt() - 1)
        val sec = t.groupValues[3].takeIf { it.isNotEmpty() }?.toInt() ?: 0
        val ms = days * 86_400_000L + hour * 3_600_000L + t.groupValues[2].toInt() * 60_000L + sec * 1000L
        return ms - offset * 60_000L
    }

    // ---- block splitter ----

    private const val MARKER = "class=\"outer-cell"

    /** Cuts incoming text into one string per `outer-cell` block; any chunking gives the same blocks. */
    class BlockSplitter {
        private val buf = StringBuilder()
        private var started = false

        fun push(text: CharSequence, out: (String) -> Unit) {
            buf.append(text)
            var from = 0
            if (!started) {
                val first = buf.indexOf(MARKER)
                if (first < 0) {
                    if (buf.length > MARKER.length) buf.delete(0, buf.length - MARKER.length)
                    return
                }
                started = true
                from = first
            }
            while (true) {
                val next = buf.indexOf(MARKER, from + 1)
                if (next < 0) break
                out(buf.substring(from, next))
                from = next
            }
            buf.delete(0, from)
        }

        fun end(out: (String) -> Unit) {
            if (started && buf.isNotEmpty()) out(buf.toString())
            buf.setLength(0)
        }
    }

    // ---- block parser ----

    sealed interface BlockResult {
        data class Watch(val entry: HistoryEntry) : BlockResult
        data class Search(val entry: SearchEntry) : BlockResult
        data class Skip(val reason: SkipReason) : BlockResult
    }

    private fun boldLabels(block: String, from: Int): Int {
        var n = 0
        var i = block.indexOf("<b>", from)
        while (i >= 0) { n++; i = block.indexOf("<b>", i + 3) }
        return n
    }

    fun parseBlock(block: String): BlockResult {
        val header = HEADER.find(block)?.groupValues?.get(1) ?: ""
        if (header.contains("music", ignoreCase = true)) return BlockResult.Skip(SkipReason.Music)
        val at0 = block.indexOf("body-1\">")
        if (at0 < 0) return BlockResult.Skip(SkipReason.Invalid)
        val start = at0 + 8
        val end = block.indexOf("</div>", start)
        val cell = block.substring(start, if (end < 0) block.length else end)
        // A caption with a details line (a third bold label between "Products" and "Why am I seeing this") is an ad.
        if (end >= 0 && (block.indexOf("Google Ads", end) >= 0 || boldLabels(block, end) >= 3)) return BlockResult.Skip(SkipReason.Ad)

        val links = LINK.findAll(cell).toList()
        if (links.isEmpty()) return BlockResult.Skip(if (leadVerb(cell) == Lead.Watch) SkipReason.Removed else SkipReason.Other)
        var at: Long? = null
        val parts = cell.split("<br>")
        var i = parts.size - 1
        while (i >= 0 && at == null) { at = parseDate(parts[i]); i-- }
        if (at == null) return BlockResult.Skip(SkipReason.Invalid)

        val href = decodeEntities(links[0].groupValues[1])
        val text = decodeEntities(links[0].groupValues[2]).trim()
        if ("search_query=" in href) {
            return if (text.isEmpty()) BlockResult.Skip(SkipReason.Invalid) else BlockResult.Search(SearchEntry(text, at))
        }
        if ("/post/" in href) return BlockResult.Skip(SkipReason.Post)
        if ("/shorts/" in href) return BlockResult.Skip(SkipReason.Shorts)
        val videoId = WATCH_URL.find(href)?.groupValues?.get(1) ?: return BlockResult.Skip(SkipReason.Other)
        val channel = links.firstOrNull { CHANNEL_URL.containsMatchIn(it.groupValues[1]) } ?: return BlockResult.Skip(SkipReason.Removed)
        if (text.isEmpty() || HTTP.containsMatchIn(text)) return BlockResult.Skip(SkipReason.Removed)
        return BlockResult.Watch(
            HistoryEntry(videoId, text, CHANNEL_URL.find(channel.groupValues[1])!!.groupValues[1], decodeEntities(channel.groupValues[2]).trim(), at),
        )
    }

    // ---- drivers ----

    /** Feed text in any chunking; [end] returns everything parsed. */
    class Parser {
        private val splitter = BlockSplitter()
        private val watch = ArrayList<HistoryEntry>()
        private val searches = ArrayList<SearchEntry>()
        private val skipped = LinkedHashMap<SkipReason, Int>()

        private fun take(block: String) {
            when (val r = parseBlock(block)) {
                is BlockResult.Watch -> watch.add(r.entry)
                is BlockResult.Search -> searches.add(r.entry)
                is BlockResult.Skip -> skipped[r.reason] = (skipped[r.reason] ?: 0) + 1
            }
        }

        fun push(text: CharSequence) = splitter.push(text, ::take)

        fun end(): HistoryParse {
            splitter.end(::take)
            return HistoryParse(watch, searches, skipped)
        }
    }

    private const val CHUNK = 1 shl 16

    /** Whole text in memory (tests, small files). */
    fun parse(text: String): HistoryParse {
        val p = Parser()
        var i = 0
        while (i < text.length) { p.push(text.subSequence(i, minOf(text.length, i + CHUNK))); i += CHUNK }
        return p.end()
    }

    /** Reads the reader in 64K chunks; memory stays at one block plus one chunk, whatever the file size. */
    fun parse(reader: Reader): HistoryParse {
        val p = Parser()
        val buf = CharArray(CHUNK)
        while (true) {
            val n = reader.read(buf)
            if (n < 0) break
            p.push(java.nio.CharBuffer.wrap(buf, 0, n))
        }
        return p.end()
    }
}
