package it.micheledg.materialious.data

import androidx.paging.PagingSource
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PagingTest {
    private suspend fun <K : Any, V : Any> PagingSource<K, V>.first(key: K? = null) =
        load(PagingSource.LoadParams.Refresh(key, 20, false)) as PagingSource.LoadResult.Page

    @Test fun numberedSourceEndsOnAnEmptyPage() = runTest {
        val src = numberedSource { n -> if (n <= 2) listOf("a$n") else emptyList() }
        val p1 = src.first()
        assertEquals(listOf("a1"), p1.data); assertEquals(2, p1.nextKey)
        val p2 = src.first(2)
        assertEquals(3, p2.nextKey)
        val p3 = src.first(3)
        assertTrue(p3.data.isEmpty()); assertNull(p3.nextKey)
    }

    @Test fun continuationSourceFollowsTokensUntilNone() = runTest {
        val seen = mutableListOf<String?>()
        val src = continuationSource { t -> seen += t; if (t == null) Paged(listOf(1, 2), "t2") else Paged(listOf(3), null) }
        val first = src.first()
        assertEquals("t2", first.nextKey)
        val second = src.first("t2")
        assertNull(second.nextKey)
        assertEquals(listOf(null, "t2"), seen)
    }

    @Test fun chunkedSourceShowsALongListAChunkAtATime() = runTest {
        val src = chunkedSource((1..30).toList(), chunk = 12)
        val a = src.first(); assertEquals(12, a.data.size); assertEquals(12, a.nextKey)
        val b = src.first(12); assertEquals(13, b.data.first()); assertEquals(24, b.nextKey)
        val c = src.first(24); assertEquals(6, c.data.size); assertNull(c.nextKey)
        assertTrue(chunkedSource(emptyList<Int>()).first().data.isEmpty())
    }

    @Test fun aFailureBecomesAnErrorResultNotACrash() = runTest {
        val src = numberedSource<String> { throw java.io.IOException("offline") }
        val r = src.load(PagingSource.LoadParams.Refresh(null, 20, false))
        assertTrue(r is PagingSource.LoadResult.Error)
    }

    @Test fun thumbnailPickingTakesTheWidestStillAndResolvesRelativeUrls() {
        val thumbs = listOf(
            Thumbnail("maxres", "/vi/x/maxres.jpg", 1280, 720),
            Thumbnail("medium", "/vi/x/mq.jpg", 320, 180),
            Thumbnail("high", "/vi/x/hq.jpg", 480, 360),
        )
        assertEquals("https://yt.example/vi/x/maxres.jpg", Thumbs.best(thumbs, "https://yt.example/"))
        assertEquals("https://i/x.jpg", Thumbs.absolute("//i/x.jpg", "https://yt.example"))
        assertNull(Thumbs.best(emptyList(), "https://yt.example"))
    }

    @Test fun aPageWithNothingToShowIsNotTheEnd() = runTest {
        val src = numberedSource(shown = { l: List<String> -> l.filter { it != "hidden" } }) { n -> if (n < 4) listOf("hidden") else if (n == 4) listOf("a") else emptyList() }
        val p = src.first()
        assertEquals(listOf("a"), p.data); assertEquals(5, p.nextKey)
    }

    @Test fun pagesThatNeverShowAnythingEnd() = runTest {
        var asked = 0
        val p = numberedSource(shown = { _: List<String> -> emptyList() }) { asked++; listOf("same") }.first()
        assertNull(p.nextKey); assertTrue(asked in 2..10)
    }
}
