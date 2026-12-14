package it.micheledg.materialious.app.ui

import it.micheledg.materialious.feed.Profile
import it.micheledg.materialious.feed.Signals
import it.micheledg.materialious.feed.TopicEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeTopicsTest {
    private val now = 1_796_904_000_000L
    private fun profile(vararg topics: Pair<String, Double>) =
        Profile(topics = topics.associate { (t, w) -> t to mapOf("d1" to TopicEntry(w, now / 60_000)) })

    @Test fun `the strongest topics come first and there are at most eight`() {
        val p = profile(*(1..12).map { "topic$it" to it.toDouble() }.toTypedArray())
        val top = HomeTopics.top(p, now)
        assertEquals(8, top.size)
        assertEquals("topic12", top.first())
        assertEquals("topic5", top.last())
    }

    @Test fun `a bigram beats a stronger single word and swallows the words it is made of`() {
        val p = profile("formula one" to 8.0, "formula" to 10.0, "one" to 9.0, "pasta" to 7.0)
        // "formula" alone weighs more, but the bigram is preferred and the words of it are not repeated.
        assertEquals(listOf("formula one", "pasta"), HomeTopics.top(p, now))
    }

    @Test fun `a topic is shown in title case`() {
        assertEquals("Formula One", HomeTopics.title("formula one"))
        assertEquals("Pasta", HomeTopics.title("pasta"))
    }

    @Test fun `a title matches a topic by whole words`() {
        assertTrue(HomeTopics.matches("Formula One: the race recap", "formula one"))
        assertTrue(HomeTopics.matches("Pasta alla carbonara", "pasta"))
        assertFalse(HomeTopics.matches("Pastas of the world", "pasta"))
        assertFalse(HomeTopics.matches("Formula 2 and one more", "formula one"))
    }

    @Test fun `an empty profile has no topic chips`() {
        assertEquals(emptyList<String>(), HomeTopics.top(Profile.EMPTY, now))
        // Signals that learned nothing do not invent any.
        assertEquals(emptyList<String>(), HomeTopics.top(Signals.recordClick(Profile.EMPTY, "d1", now, "UC1"), now))
    }
}
