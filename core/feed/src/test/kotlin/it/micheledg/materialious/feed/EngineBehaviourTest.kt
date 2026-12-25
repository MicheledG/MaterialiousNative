package it.micheledg.materialious.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** What the vectors only imply: the serializer, the size budget, the wire rows, the zip and the impression rule. */
class EngineBehaviourTest {
    private val now = 1_796_904_000_000L

    private fun big(): Profile {
        var p = Profile.EMPTY
        for (i in 0 until 700) p = Signals.recordWatch(p, "d1", now, WatchSignal("UC${"%022d".format(i)}", "alpha$i beta$i gamma$i", emptyList(), 300.0, 600.0))
        return p
    }

    @Test fun `canonical json sorts keys, writes whole numbers plain and escapes everything above ascii`() {
        val p = Profiles.setTopicPref(Profile.EMPTY, PhraseKind.Follow, "Café Münster", true, 5)
        val text = Profiles.serialize(p, now)
        assertTrue(text, text.contains("\"follow\":{\"cafe munster\":[true,5]}"))
        assertEquals("[1,0.5,\"\\u00e9\\n\"]", CanonicalJson.write(kotlinx.serialization.json.Json.parseToJsonElement("[1.0,0.5,\"é\\n\"]")))
        assertTrue(text.all { it.code < 0x80 })
    }

    @Test fun `a profile survives serialize and parse`() {
        val p = Signals.recordLike(Signals.recordWatch(Profile.EMPTY, "d1", now, WatchSignal("UC1", "rust tutorial", emptyList(), 100.0, 200.0)), "d1", now, "UC1", "rust tutorial")
        val back = Profiles.parse(Profiles.serialize(p, now))
        assertEquals(Profiles.serialize(p, now), Profiles.serialize(back, now))
    }

    @Test fun `the serialized profile stays under the budget and keeps the best channels`() {
        val p = big()
        val text = Profiles.serialize(p, now)
        assertTrue("${text.length}", text.length <= FeedConstants.MAX_PROFILE_BYTES)
        val back = Profiles.parse(text)
        assertTrue(back.channels.size <= FeedConstants.MAX_CHANNELS)
        assertTrue(back.topics.size <= FeedConstants.MAX_TOPICS)
    }

    @Test fun `the rows are 2000 character chunks and a count, and join back to the text`() {
        val text = Profiles.serialize(big(), now)
        val rows = ProfileWire.rows(text)
        val n = rows.getValue(ProfileWire.COUNT_KEY).toInt()
        assertEquals((text.length + 1999) / 2000, n)
        assertTrue((0 until n).all { rows.getValue("feedProfile.$it").length <= 2000 })
        assertEquals(text, ProfileWire.assemble(n) { rows["feedProfile.$it"] })
        assertNull(ProfileWire.assemble(n) { if (it == 1) null else rows["feedProfile.$it"] })
        assertEquals(n + 1, ProfileWire.keys(n).size)
        assertNull(ProfileWire.count("abc"))
    }

    @Test fun `merge is commutative and idempotent on two devices`() {
        val a = Signals.recordClick(Signals.recordWatch(Profile.EMPTY, "d1", now, WatchSignal("UC1", "rust", emptyList(), 100.0, 100.0)), "d1", now, "UC1")
        val b = Signals.recordImpressions(Signals.recordWatch(Profile.EMPTY, "d2", now + 60_000, WatchSignal("UC1", "pasta", emptyList(), 100.0, 100.0)), "d2", now, listOf("UC1", "UC2"))
        val ab = Profiles.merge(a, b)
        assertEquals(Profiles.serialize(ab, now), Profiles.serialize(Profiles.merge(b, a), now))
        assertEquals(Profiles.serialize(ab, now), Profiles.serialize(Profiles.merge(ab, ab), now))
        assertEquals(setOf("d1", "d2"), ab.channels.getValue("UC1").keys)
    }

    @Test fun `the newer preference wins whichever side it is on`() {
        val old = Profiles.setPriority(Profile.EMPTY, "UC1", Priority.Less, 10)
        val new = Profiles.setPriority(Profile.EMPTY, "UC1", Priority.More, 20)
        assertEquals(Priority.More, Profiles.priorityOf(Profiles.merge(old, new), "UC1"))
        assertEquals(Priority.More, Profiles.priorityOf(Profiles.merge(new, old), "UC1"))
    }

    @Test fun `impressions count once after a second at half visible`() {
        val t = ImpressionTracker()
        assertFalse(t.report("v", 0.6, 0))
        assertFalse(t.report("v", 0.6, 900))
        assertTrue(t.report("v", 0.6, 1000))
        assertFalse(t.report("v", 0.9, 5000))
        // A dip below half starts the second again.
        assertFalse(t.report("w", 0.7, 0))
        assertFalse(t.report("w", 0.3, 600))
        assertFalse(t.report("w", 0.7, 700))
        assertFalse(t.report("w", 0.7, 1600))
        assertTrue(t.report("w", 0.7, 1700))
    }

    @Test fun `a watch under ten seconds or with no duration is ignored`() {
        assertEquals(Profile.EMPTY, Signals.recordWatch(Profile.EMPTY, "d", now, WatchSignal("UC1", "x", emptyList(), 9.0, 600.0)))
        assertEquals(Profile.EMPTY, Signals.recordWatch(Profile.EMPTY, "d", now, WatchSignal("UC1", "x", emptyList(), 60.0, 0.0)))
        assertEquals(Profile.EMPTY, Signals.recordWatch(Profile.EMPTY, "d", now, WatchSignal("", "x", emptyList(), 60.0, 100.0)))
    }

    private val history = """[{"header":"YouTube","title":"Watched Rust tutorial","titleUrl":"https://www.youtube.com/watch?v=aaaaaaaaaa1","subtitles":[{"name":"A","url":"https://www.youtube.com/channel/UCaaaaaaaaaaaaaaaaaaaaaa"}],"time":"2026-12-05T10:00:00.000Z"}]"""

    private fun zip(vararg files: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z -> for ((n, c) in files) { z.putNextEntry(ZipEntry(n)); z.write(c.toByteArray()); z.closeEntry() } }
        return out.toByteArray()
    }

    @Test fun `the zip is read for its three files and nothing else`() {
        val bytes = zip(
            "Takeout/YouTube and YouTube Music/history/watch-history.json" to history,
            "Takeout/YouTube and YouTube Music/history/search-history.json" to "[]",
            "Takeout/YouTube and YouTube Music/subscriptions/subscriptions.csv" to "Channel Id,Channel Url,Channel Title\nUCaaaaaaaaaaaaaaaaaaaaaa,http://www.youtube.com/channel/UCaaaaaaaaaaaaaaaaaaaaaa,A\n",
            "Takeout/YouTube and YouTube Music/playlists/Liked videos.csv" to "Video ID,Playlist Video Creation Timestamp\naaaaaaaaaa1,2026-12-06T10:00:00+00:00\n",
            "Takeout/archive_browser.html" to "<html>",
        )
        val seed = Takeout.importZip(bytes.inputStream(), now)
        assertEquals(1, seed.stats.historyEntries)
        assertEquals(1, seed.stats.subscriptions)
        assertEquals(1, seed.stats.liked)
        assertEquals(listOf("aaaaaaaaaa1"), seed.likedVideoIds)
    }

    @Test fun `importing the same export twice leaves the profile as it was after the first`() {
        val seed = Takeout.buildSeed(TakeoutInput(history), now)
        val once = Takeout.applySeed(Profile.EMPTY, seed)
        assertEquals(Profiles.serialize(once, now), Profiles.serialize(Takeout.applySeed(once, seed), now))
        val live = Signals.recordClick(once, "d1", now, "UCaaaaaaaaaaaaaaaaaaaaaa")
        assertTrue(Takeout.applySeed(live, seed).channels.getValue("UCaaaaaaaaaaaaaaaaaaaaaa").containsKey("d1"))
    }

    @Test fun `path classification goes by shape in any locale`() {
        val root = "Takeout/YouTube e YouTube Music"
        assertEquals(TakeoutKind.History, Takeout.classifyPath("$root/cronologia/cronologia visualizzazioni.html"))
        assertEquals(TakeoutKind.History, Takeout.classifyPath("$root/cronologia/cronologia delle ricerche.html"))
        assertEquals(TakeoutKind.WatchHistory, Takeout.classifyPath("Takeout/YouTube and YouTube Music/history/watch-history.json"))
        assertEquals(TakeoutKind.Csv, Takeout.classifyPath("$root/iscrizioni/iscrizioni.csv"))
        assertEquals(TakeoutKind.Liked, Takeout.classifyPath("$root/playlist/Video piaciuti.csv"))
        assertNull(Takeout.classifyPath("Takeout/archive_browser.html"))
        assertNull(Takeout.classifyPath("Takeout/Drive/notes/list.csv"))
    }

    @Test fun `a large html history streams through in chunks and matches the whole-text parse`() {
        fun block(i: Int) = "<div class=\"outer-cell mdl-cell\"><div class=\"mdl-grid\"><p class=\"mdl-typography--title\">YouTube<br></p>" +
            "<div class=\"content-cell mdl-typography--body-1\">Hai guardato <a href=\"https://www.youtube.com/watch?v=v${"%010d".format(i)}\">Titolo $i</a><br>" +
            "<a href=\"https://www.youtube.com/channel/UCaaaaaaaaaaaaaaaaaaaaaa\">Canale</a><br>${1 + i % 28} dic 2026, 12:00:00 CET<br></div></div></div>"
        val text = "<html><body>" + (0 until 20_000).joinToString("") { block(it) } + "</body></html>"
        val whole = HtmlHistory.parse(text)
        assertEquals(20_000, whole.watch.size)
        val streamed = Takeout.parseHistoryStream(text.byteInputStream())
        assertEquals(whole.watch, streamed.watch)
    }

    @Test fun `the discovery share is the integer Bresenham of the spec`() {
        assertEquals(0, (0 until 100).count { Ranker.exploreSlot(it, 0) })
        assertEquals(25, (0 until 100).count { Ranker.exploreSlot(it, 50) })
        assertEquals(50, (0 until 100).count { Ranker.exploreSlot(it, 100) })
        assertEquals(0.85, Ranker.mmrLambda(0), 1e-12)
        assertEquals(0.55, Ranker.mmrLambda(100), 1e-12)
    }

    private fun watch(p: Profile, ch: String, title: String) =
        Signals.recordWatch(p, "d1", now, WatchSignal(ch, title, emptyList(), 300.0, 600.0))

    @Test fun `one long title backs no chip and a recurring topic does`() {
        var p = watch(Profile.EMPTY, "chA", "Che cosa sta succedendo fuori Vasseur Ferrari Monza podio")
        assertTrue(Chips.topicChips(p, now).isEmpty())
        for ((ch, t) in listOf("chA" to "Juventus Napoli sintesi", "chB" to "Juventus Roma gol", "chC" to "Juventus Inter analisi",
            "chA" to "Mechanical keyboards review", "chB" to "Best mechanical keyboards", "chC" to "Mechanical switches")) p = watch(p, ch, t)
        assertEquals(listOf("juventus", "mechanical"), Chips.topicChips(p, now))
    }

    @Test fun `the channel hash matches the TypeScript one and a legacy entry keeps its lower bound`() {
        assertEquals(3716506781L, Profiles.channelHash("chA"))
        val legacy = Profile(topics = mapOf("pasta" to mapOf("d1" to TopicEntry(4.5, now / 60_000))))
        assertEquals(TopicSupport(5, 2), Profiles.topicSupport(legacy, "pasta"))
        val parsed = Profiles.parse(Profiles.serialize(legacy, now))
        assertNull(parsed.topics.getValue("pasta").getValue("d1").videos)
    }

    @Test fun `a topic is searched with the word that goes with it in the watched titles`() {
        val races = listOf("Monaco Grand Prix 2026 | F1 Highlights", "Grand Prix d'Italia: la gara di F1", "F1: Grand Prix del Belgio 2026", "How to bake bread").map { it to "" }
        assertEquals("grand prix f1", Chips.query("grand prix", races))
        assertEquals("two titles are a chance", "grand prix", Chips.query("grand prix", races.drop(1)))
        assertEquals("a rare word does not stand for the topic", "grand prix", Chips.query("grand prix", races + List(6) { "Grand Prix number$it" to "" }))
        assertEquals("grand prix", Chips.query("grand prix", emptyList()))
        assertEquals("grand prix formula", Chips.query("grand prix", listOf("Monaco", "Italian", "Belgian").map { "$it Grand Prix" to "FORMULA 1" }))
    }
}
