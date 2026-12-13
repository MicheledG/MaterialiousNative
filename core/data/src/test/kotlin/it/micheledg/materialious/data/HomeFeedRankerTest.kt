package it.micheledg.materialious.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeFeedRankerTest {
    private val now = 10_000_000L
    private val hour = 3600L
    private val day = 24 * hour

    private fun sub(id: String, channel: String, ageSeconds: Long = hour, short: Boolean = false, live: Boolean = false) =
        RankCandidate(id, channel, now - ageSeconds, isShort = short, isLive = live)

    private fun rec(id: String, channel: String) = RankCandidate(id, channel, 0, recommended = true)

    private fun ids(subs: List<RankCandidate>, recs: List<RankCandidate> = emptyList(), signals: RankSignals = RankSignals(), options: RankOptions = RankOptions()) =
        HomeFeedRanker.rank(subs, recs, now, signals, options).map { it.videoId }

    @Test fun `a fresh video outranks an old one`() {
        assertEquals(listOf("new", "old"), ids(listOf(sub("old", "A", 10 * day), sub("new", "B", hour))))
    }

    @Test fun `the half life is three days`() {
        val fresh = HomeFeedRanker.freshness(sub("a", "A", 3 * day), now, RankOptions())
        assertEquals(0.5, fresh, 1e-9)
    }

    @Test fun `a prolific channel is capped at two in the first twenty slots`() {
        val flood = (1..30).map { sub("dazn$it", "DAZN", hour * it / 10) }
        val others = (1..25).map { sub("o$it", "C$it", 10 * day + hour * it) }
        val top = ids(flood + others).take(20)
        assertEquals(2, top.count { it.startsWith("dazn") })
    }

    @Test fun `the surplus of a prolific channel is not lost`() {
        val flood = (1..30).map { sub("dazn$it", "DAZN", hour * it / 10) }
        val others = (1..25).map { sub("o$it", "C$it", day + hour * it) }
        assertEquals(55, ids(flood + others).size)
    }

    @Test fun `two in a row never share a channel while another channel is left`() {
        val subs = (1..6).map { sub("a$it", "A", hour * it) } + (1..6).map { sub("b$it", "B", hour * it + 1) } + sub("c", "C", day)
        val out = HomeFeedRanker.rank(subs, emptyList(), now)
        // Past the rule's reach (only A and B left at the end) pairs are allowed, but never while an alternative exists.
        out.zipWithNext().forEachIndexed { i, (x, y) ->
            val rest = out.drop(i + 1).map { it.channelId }.toSet()
            if (x.channelId == y.channelId) assertTrue("alternative existed at $i", (rest - x.channelId).isEmpty())
        }
    }

    @Test fun `repetition lowers the next video of a channel`() {
        // B's second video is fresher than C's only one, but the 0.5 penalty puts C first.
        val out = ids(listOf(sub("b1", "B", hour), sub("b2", "B", 2 * hour), sub("c1", "C", 20 * hour), sub("d1", "D", 5 * day)))
        assertEquals(listOf("b1", "c1", "b2", "d1"), out)
    }

    @Test fun `every third slot is a recommendation while any remain`() {
        val subs = (1..8).map { sub("s$it", "S$it", hour * it) }
        val recs = (1..4).map { rec("r$it", "R$it") }
        val out = ids(subs, recs)
        assertEquals(listOf("r1", "r2", "r3", "r4"), out.filter { it.startsWith("r") })
        assertEquals(listOf(2, 5, 8, 11), out.indices.filter { out[it].startsWith("r") })
    }

    @Test fun `recommendations alone still fill the list and so do subscriptions`() {
        assertEquals(listOf("r1", "r2"), ids(emptyList(), listOf(rec("r1", "R1"), rec("r2", "R2"))))
        assertEquals(listOf("s1"), ids(listOf(sub("s1", "S")), emptyList()))
    }

    @Test fun `a recommendation of a subscribed video is not listed twice and the subscription copy wins`() {
        val out = HomeFeedRanker.rank(listOf(sub("x", "A")), listOf(rec("x", "A")), now)
        assertEquals(1, out.size)
        assertFalse(out.single().recommended)
    }

    @Test fun `watched, hidden and short videos are dropped`() {
        val subs = listOf(sub("w", "A"), sub("h", "B"), sub("hc", "H"), sub("short", "C", short = true), sub("ok", "D"))
        val out = ids(subs, signals = RankSignals(watched = setOf("w"), hiddenVideos = setOf("h"), hiddenChannels = setOf("H")))
        assertEquals(listOf("ok"), out)
    }

    @Test fun `shorts come back when the viewer asks for them`() {
        assertEquals(listOf("short"), ids(listOf(sub("short", "C", short = true)), options = RankOptions(allowShorts = true)))
    }

    @Test fun `a recommendation already in the history is dropped but a started subscription video stays`() {
        val out = ids(listOf(sub("s", "A")), listOf(rec("r", "B")), RankSignals(seen = setOf("s", "r")))
        assertEquals(listOf("s"), out)
    }

    @Test fun `only one live or upcoming video is kept`() {
        val out = ids(listOf(sub("l1", "A", live = true), sub("l2", "B", live = true), sub("v", "C", day)))
        assertEquals(setOf("l1", "v"), out.toSet())
        assertEquals(2, out.size)
    }

    @Test fun `the live chip lifts the limit`() {
        val out = ids(listOf(sub("l1", "A", live = true), sub("l2", "B", live = true)), options = RankOptions(maxLive = Int.MAX_VALUE))
        assertEquals(2, out.size)
    }

    @Test fun `the same input gives the same order`() {
        val subs = (1..40).map { sub("s$it", "C${it % 7}", hour * (it % 5)) }
        val recs = (1..12).map { rec("r$it", "R${it % 4}") }
        assertEquals(ids(subs, recs), ids(subs.reversed().reversed(), recs.toList()))
    }

    @Test fun `ties keep the input order`() {
        val out = ids(listOf(sub("a", "A", hour), sub("b", "B", hour), sub("c", "C", hour)))
        assertEquals(listOf("a", "b", "c"), out)
    }

    @Test fun `unknown dates sit between a new and an old video`() {
        val out = ids(listOf(sub("old", "A", 20 * day), sub("fresh", "B", hour)), listOf(rec("r", "R")), options = RankOptions(recommendEvery = 2))
        assertEquals(listOf("fresh", "r", "old"), out)
    }

    @Test fun `a change under the viewer's finger changes only below it`() {
        val shown = listOf("a", "b", "c", "d")
        val ranked = listOf("r", "a", "c", "b", "e", "d")
        assertEquals(listOf("a", "b", "r", "c", "e", "d"), HomeFeedRanker.keepingPrefix(shown, 2, ranked))
        assertEquals(ranked, HomeFeedRanker.keepingPrefix(shown, 0, ranked))
        // What the new ranking dropped is not kept.
        assertEquals(listOf("a", "c", "r"), HomeFeedRanker.keepingPrefix(listOf("a", "gone", "c"), 3, listOf("c", "r", "a")))
    }
}
