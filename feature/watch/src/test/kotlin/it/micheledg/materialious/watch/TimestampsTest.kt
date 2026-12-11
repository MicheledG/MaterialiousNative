package it.micheledg.materialious.watch

import org.junit.Assert.assertEquals
import org.junit.Test

class TimestampsTest {
    @Test fun `minutes and seconds`() {
        val t = findTimestamps("Intro 1:23 then").single()
        assertEquals(83_000L, t.positionMs)
        assertEquals("1:23", "Intro 1:23 then".substring(t.start, t.end))
    }

    @Test fun `hours`() = assertEquals(3_723_000L, findTimestamps("at 1:02:03").single().positionMs)

    @Test fun `several in order`() = assertEquals(listOf(5_000L, 600_000L), findTimestamps("0:05 and 10:00").map { it.positionMs })

    @Test fun `not a time`() {
        assertEquals(emptyList<Timestamp>(), findTimestamps("ratio 16:9, score 3:75, v1.2.3, 12:345"))
    }
}
