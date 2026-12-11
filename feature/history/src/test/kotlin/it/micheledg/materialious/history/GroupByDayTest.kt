package it.micheledg.materialious.history

import androidx.paging.PagingData
import androidx.paging.testing.asSnapshot
import it.micheledg.materialious.data.HistoryEntry
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class GroupByDayTest {
    private fun at(day: String, hour: Int) = LocalDate.parse(day).atTime(hour, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
    private fun entry(id: String, at: Long) = HistoryEntry(id, id, "c", null, "", 60, 0, at)

    @Test fun aHeadingOpensEachDay() = runTest {
        val rows = flowOf(groupByDay(PagingData.from(listOf(entry("a", at("2026-12-10", 20)), entry("b", at("2026-12-10", 9)), entry("c", at("2026-12-08", 9)))), ZoneOffset.UTC)).asSnapshot()
        assertEquals(
            listOf("day:2026-12-10", "a", "b", "day:2026-12-08", "c"),
            rows.map { if (it is HistoryRow.Day) "day:${it.day}" else (it as HistoryRow.Entry).entry.videoId },
        )
    }
}
