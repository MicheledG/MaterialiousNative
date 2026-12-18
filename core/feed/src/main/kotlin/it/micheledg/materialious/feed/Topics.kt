package it.micheledg.materialious.feed

import java.text.Normalizer
import kotlin.math.ln

/** Tokenizer, stopwords, bigrams, idf and Jaccard of the feed engine. */
object Topics {
    private val STOP_EN = ("the and for are but not you your all any can had her was one our out has have him his how its let may new now old see two way who did get got she too use from with that this they them then than what when where which will would about after again also been before being both could does doing down each few into just more most much must only other over own same should some such there these those through under until very were while here official video videos full episode part channel live new best top vs going happening really today inside outside tonight yesterday tomorrow now here there still even ever never always again away back down off over under next last first just like make made making take took look looking come coming goes gone went know thing things many something anything everything").split(' ')
    private val STOP_IT = ("alla allo alle agli all nei perche perché cosi così quando dove che chi con per tra fra una uno gli dei del della delle dello degli dal dalla dalle nel nella nelle nello negli sul sulla sulle sono come anche questo questa questi queste quello quella piu più non mia mio miei sue suo suoi tuo tua loro cosa cose fare fatto ogni ancora tutto tutti tutte molto dopo prima sempre solo essere stato stati avere ecco ecco video puntata completa ufficiale nuovo nuova nuovi nuove migliori migliore sta stai stanno sto stiamo stare fuori dentro sopra sotto ora oggi ieri domani qui qua la li via gia poi mai tanto poco senza contro verso mentre dire andare vedere succedendo succede successo fatto fanno faccio puo possono posso vuole voglio devo deve ecco dove perche cosa cose hanno aveva era erano sia siamo siete avere stata stato sono").split(' ')

    private val MARKS = Regex("\\p{M}+")
    private val WORD = Regex("[\\p{L}\\p{N}]+")
    private val ALL_DIGITS = Regex("^\\p{N}+$")

    /** Lowercase, strip diacritics. */
    fun fold(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD).replace(MARKS, "").lowercase(java.util.Locale.ROOT)

    private val STOPWORDS: Set<String> = (STOP_EN + STOP_IT).map(::fold).toSet()

    /** All words of the text, folded, in order, stopwords included. */
    fun words(text: String): List<String> = WORD.findAll(fold(text)).map { it.value }.toList()

    private fun keepWord(w: String): Boolean {
        if (w.length < 3) return false
        if (ALL_DIGITS.containsMatchIn(w)) return false
        return w !in STOPWORDS
    }

    /** Unigrams in order of first appearance, then bigrams of adjacent kept words found in [bigrams]; at most 12. */
    fun tokenize(text: String, bigrams: Set<String> = emptySet()): List<String> {
        val kept = words(text).map { if (keepWord(it)) it else null }
        val out = LinkedHashSet<String>()
        for (w in kept) if (w != null) out.add(w)
        if (bigrams.isNotEmpty()) {
            for (i in 0 until kept.size - 1) {
                val a = kept[i]
                val b = kept[i + 1]
                if (a != null && b != null && "$a $b" in bigrams) out.add("$a $b")
            }
        }
        return out.take(FeedConstants.TOPICS_PER_TITLE)
    }

    fun bigramsOf(text: String): Set<String> {
        val kept = words(text).map { if (keepWord(it)) it else null }
        val out = LinkedHashSet<String>()
        for (i in 0 until kept.size - 1) {
            val a = kept[i]
            val b = kept[i + 1]
            if (a != null && b != null) out.add("$a $b")
        }
        return out
    }

    /** Bigrams seen in at least 3 of the given titles. */
    fun frequentBigrams(titles: Collection<String>): Set<String> {
        val counts = HashMap<String, Int>()
        for (t in titles) for (b in bigramsOf(t)) counts[b] = (counts[b] ?: 0) + 1
        return counts.filterValues { it >= FeedConstants.BIGRAM_MIN_COUNT }.keys
    }

    /** Normalised form of a user typed follow/block phrase. */
    fun normalizePhrase(text: String): String = words(text).joinToString(" ")

    fun containsPhrase(textWords: String, phrase: String): Boolean =
        phrase.isNotEmpty() && " $textWords ".contains(" $phrase ")

    /** idf over a candidate batch: ln(1 + M/(1+df)) / ln(1 + M). */
    fun idfTable(batch: List<List<String>>): (String) -> Double {
        val df = HashMap<String, Int>()
        for (tokens in batch) for (t in tokens.toSet()) df[t] = (df[t] ?: 0) + 1
        val m = batch.size
        val norm = ln(1.0 + m)
        return { token -> if (m == 0) 0.0 else ln(1.0 + m.toDouble() / (1.0 + (df[token] ?: 0))) / norm }
    }

    fun jaccard(a: List<String>, b: List<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val sa = a.toSet()
        val sb = b.toSet()
        val inter = sa.count { it in sb }
        return inter.toDouble() / (sa.size + sb.size - inter)
    }
}
