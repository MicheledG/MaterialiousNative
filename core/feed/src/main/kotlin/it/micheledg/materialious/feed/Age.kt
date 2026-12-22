package it.micheledg.materialious.feed

import it.micheledg.materialious.feed.FeedConstants.DAY_MS

/**
 * The age of a video from the words a list shows ("2 days ago", "3 giorni fa", "1y ago"). Related, search and
 * channel lists give no timestamp, and without an age an old upload ranks like a new one. Port of `age.ts`.
 */
object Age {
    private const val HOUR = DAY_MS / 24

    /** Folded unit words and abbreviations, English and Italian. */
    private val UNITS: Map<String, Long> = listOf(
        1000L to "s sec secs second seconds secondo secondi",
        60_000L to "m min mins minute minutes minuto minuti",
        HOUR to "h hr hrs hour hours ora ore",
        DAY_MS to "d day days g gg giorno giorni",
        7 * DAY_MS to "w wk wks week weeks sett settimana settimane",
        30 * DAY_MS to "mo mos month months mese mesi",
        365 * DAY_MS to "y yr yrs year years anno anni",
    ).flatMap { (ms, names) -> names.split(' ').map { it to ms } }.toMap()

    private val AGO = Regex("(^|[^a-z])(ago|fa)([^a-z]|$)")

    /** The no-break spaces are spelled out: `\\s` alone does not hold them on every runtime, and it does in JavaScript. */
    private val AMOUNT = Regex("(?:^|[\\s\\u00A0\\u2007\\u202F])(\\d+|an?|una?|un')[\\s\\u00A0\\u2007\\u202F]*([a-z]+)")

    /** Milliseconds since publication, or null when the text is not a relative age. */
    fun ofText(text: String): Long? {
        val t = text.lowercase(java.util.Locale.ROOT)
        if (!AGO.containsMatchIn(t)) return null
        val m = AMOUNT.find(t) ?: return null
        val (amount, name) = m.destructured
        val unit = UNITS[name] ?: return null
        return (if (amount.first().isDigit()) amount.toLongOrNull() ?: return null else 1L) * unit
    }
}
