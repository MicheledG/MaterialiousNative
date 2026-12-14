package it.micheledg.materialious.feed

/** Topic chips: the strongest topics, bigrams first, a unigram skipped when a chosen bigram holds it. */
object Chips {
    const val MAX = 8

    fun topicChips(profile: Profile, now: Long, max: Int = MAX): List<String> {
        val weights = Profiles.topicWeights(profile, now).entries.toList()
        val order = compareByDescending<Map.Entry<String, Double>> { it.value }.thenBy { it.key }
        val bigrams = weights.filter { ' ' in it.key }.sortedWith(order)
        val unigrams = weights.filter { ' ' !in it.key }.sortedWith(order)
        val out = ArrayList<String>()
        val used = HashSet<String>()
        for (b in bigrams) {
            if (out.size >= max) return out
            out.add(b.key)
            used.addAll(b.key.split(' '))
        }
        for (u in unigrams) {
            if (out.size >= max) break
            if (u.key in used) continue
            out.add(u.key)
        }
        return out
    }

    fun label(token: String): String =
        token.split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }

    fun matches(c: Candidate, topic: String, profile: Profile): Boolean =
        topic in Topics.tokenize((listOf(c.title) + c.keywords).joinToString(" "), Signals.knownBigrams(profile))
}
