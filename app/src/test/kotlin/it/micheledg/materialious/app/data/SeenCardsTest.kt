package it.micheledg.materialious.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SeenCardsTest {
    private val day = 86_400_000L
    private val now = 20_800 * day

    @Test fun `showings add up and fall away after two weeks`() {
        val once = SeenCards.add(emptyMap(), listOf("a", "b"), now)
        val twice = SeenCards.add(once, listOf("a"), now + day)
        assertEquals(mapOf("a" to 2, "b" to 1), SeenCards.counts(twice, now + day))
        assertEquals(mapOf("a" to 2), SeenCards.counts(twice, now + 15 * day))
        assertEquals(setOf("c"), SeenCards.add(twice, listOf("c"), now + 20 * day).keys)
    }

    @Test fun `the store holds 600 cards, the oldest and least shown leaving first`() {
        var seen = SeenCards.add(emptyMap(), listOf("old"), now)
        seen = SeenCards.add(seen, listOf("often", "often"), now + day)
        seen = SeenCards.add(seen, (1..599).map { "v$it" }, now + day)
        assertEquals(SeenCards.MAX, seen.size)
        assertTrue("old" !in seen && "often" in seen)
    }

    @Test fun `it reads back as written, a broken line left out`() {
        val seen = SeenCards.add(emptyMap(), listOf("a", "b"), now)
        assertEquals(seen, SeenCards.decode(SeenCards.encode(seen) + "\nbroken"))
        assertTrue(SeenCards.decode(null).isEmpty())
    }
}
