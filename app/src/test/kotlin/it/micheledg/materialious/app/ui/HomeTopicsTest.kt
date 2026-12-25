package it.micheledg.materialious.app.ui

import it.micheledg.materialious.app.data.HomeSignals
import it.micheledg.materialious.data.VideoItem
import it.micheledg.materialious.network.FeedVideo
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

    @Test fun `an empty profile has no topic chips`() {
        assertEquals(emptyList<String>(), HomeTopics.top(Profile.EMPTY, now))
        // Signals that learned nothing do not invent any.
        assertEquals(emptyList<String>(), HomeTopics.top(Signals.recordClick(Profile.EMPTY, "d1", now, "UC1"), now))
    }

    @Test fun `a topic leaves out what only shares its words`() {
        val races = listOf("Monaco", "Italian", "Belgian").map { race ->
            FeedVideo(videoId = race, title = "$race Grand Prix", author = "FORMULA 1", authorId = "UCf1", lengthSeconds = 600, published = now / 1000 - 60)
        }
        fun found(id: String, title: String, author: String) = VideoItem(videoId = id, title = title, author = author, authorId = "UC$id", lengthSeconds = 900, viewCount = 900_000)
        val feed = homeFeed(
            races, HomeSignals(), profile("grand prix" to 5.0), HomeChip.Topic("grand prix"), now / 1000,
            topicVideos = listOf(found("film", "Grand Prix (1966) full movie", "Films"), found("race", "Every Grand Prix of 2026", "Formula News")),
        )
        val ids = feed.sections.flatMap { s -> s.items }.map { i -> i.videoId }
        assertTrue("race" in ids)
        assertFalse("film" in ids)
    }
}
