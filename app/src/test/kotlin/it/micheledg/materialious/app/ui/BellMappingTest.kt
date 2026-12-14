package it.micheledg.materialious.app.ui

import it.micheledg.materialious.feed.Priority
import it.micheledg.materialious.ui.Bell
import org.junit.Assert.assertEquals
import org.junit.Test

class BellMappingTest {
    @Test fun `the bell maps onto the Home priority and back`() {
        assertEquals(Priority.More, priorityOf(Bell.All))
        assertEquals(Priority.Normal, priorityOf(Bell.Personalized))
        assertEquals(Priority.Less, priorityOf(Bell.None))
        for (b in Bell.entries) assertEquals(b, bellOf(priorityOf(b)))
        assertEquals(Bell.None, bellOf(Priority.Never))
    }
}
