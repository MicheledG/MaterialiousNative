package it.micheledg.materialious.data

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchHistoryRulesTest {
    @Test fun newestFirstNoRepeatsIgnoringCase() {
        assertEquals(listOf("Kotlin", "compose"), SearchHistoryRules.added(listOf("compose", "kotlin"), "Kotlin"))
    }

    @Test fun blankIsIgnoredAndTheListIsCapped() {
        assertEquals(listOf("a"), SearchHistoryRules.added(listOf("a"), "  "))
        val full = (1..SearchHistoryRules.MAX).map { "q$it" }
        assertEquals(SearchHistoryRules.MAX, SearchHistoryRules.added(full, "new").size)
        assertEquals("new", SearchHistoryRules.added(full, "new").first())
    }
}
