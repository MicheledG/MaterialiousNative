package it.micheledg.materialious.app.ui

import it.micheledg.materialious.feed.Profile
import it.micheledg.materialious.feed.Profiles
import it.micheledg.materialious.feed.Topics

/** The topic chips of Home: what the profile has learned the viewer watches most. */
object HomeTopics {
    const val MAX = 8

    /** A two-word topic counts this much more than its weight says, so "formula one" beats "formula" and "one". */
    private const val BIGRAM_PREFERENCE = 1.5

    /**
     * Up to [max] tokens of the profile's top topics, strongest first. Bigrams are preferred, and a word that is part
     * of a topic already chosen is dropped, so the row does not say the same thing twice.
     */
    fun top(profile: Profile, now: Long, max: Int = MAX): List<String> {
        val ranked = Profiles.topicWeights(profile, now).entries
            .sortedWith(compareByDescending<Map.Entry<String, Double>> { it.value * (if (' ' in it.key) BIGRAM_PREFERENCE else 1.0) }.thenBy { it.key })
        val out = ArrayList<String>()
        for ((token, _) in ranked) {
            if (out.size >= max) break
            val words = token.split(' ')
            if (words.size == 1 && out.any { token in it.split(' ') }) continue
            if (words.size > 1) out.removeAll { it.split(' ').size == 1 && it in words }
            out.add(token)
        }
        return out.take(max)
    }

    /** "formula one" as "Formula One". */
    fun title(token: String): String = token.split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.titlecase() } }

    /** Whether [title] speaks of [token]: its words contain the topic as a phrase. */
    fun matches(title: String, token: String): Boolean = Topics.containsPhrase(Topics.normalizePhrase(title), token)
}
