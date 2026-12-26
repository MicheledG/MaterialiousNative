package it.micheledg.materialious.data

import it.micheledg.materialious.network.Fetcher
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The lists read from YouTube's own answers, recorded on 2026-12-21 and trimmed to a few items. */
class InnertubeListsTest {
    private fun answer(name: String): JsonObject = Fixtures.element(name).jsonObject

    @Test fun `the related list is the secondary results with their lengths, channels and ages`() {
        val list = InnertubeParse.related(answer("innertube-next.json"))
        assertEquals(listOf("C6Vwl8bD33s", "H9gYtg2dQnQ", "ZnH9WjE7x8c", "E8gmARGvPlI"), list.map { it.videoId })
        val first = list.first()
        assertEquals("Rick Astley - Together Forever (1 Hour)", first.title)
        assertEquals("Jacob Neill", first.author)
        assertEquals("UC-ZK_AD388lNwLicR6j4umw", first.authorId)
        assertEquals(3695, first.lengthSeconds)
        assertEquals("444K", first.viewCountText)
        assertEquals("11y ago", first.publishedText)
        assertEquals(279, list.last().lengthSeconds)
        assertEquals("1.1B", list.last().viewCountText)
        // A stream that has ended is a video, not a live one.
        assertFalse(list[1].liveNow)
        assertEquals("Streamed 5h ago", list[1].publishedText)
    }

    @Test fun `a related card's views are a number`() {
        val list = InnertubeParse.related(answer("innertube-next.json"))
        assertEquals(444_000L, list.first().viewCount)
        assertEquals(1_100_000_000L, list.last().viewCount)
    }

    // Recorded from YouTube's search with the Live filter on 2026-12-21: a live's viewers are in its count text.
    @Test fun `a live search result is live, has no length and counts its viewers`() {
        val list = InnertubeParse.search(answer("innertube-search-live.json"))
        assertEquals(listOf("3EnpPgG6IHs", "gAHFnnV8SiE", "oDgsj4HKpzk"), list.map { it.videoId })
        assertTrue(list.all { it.liveNow && it.lengthSeconds == 0 })
        assertEquals(listOf(66L, 369L, 1L), list.map { it.viewCount })
        assertEquals("66 watching", list.first().viewCountText)
        assertEquals("1 watching", list.last().viewCountText)
    }

    // The lockup of a live card, in the shape of the watch page's other cards: a LIVE badge on an overlay that is
    // not the bottom one, and the viewers where the views go. Built by hand: the recorded related lists held none.
    @Test fun `a live lockup card is live wherever its badge sits and counts its viewers`() {
        fun card(overlay: String, stats: String) = Json.parseToJsonElement(
            """{"contents":{"twoColumnWatchNextResults":{"secondaryResults":{"secondaryResults":{"results":[{"lockupViewModel":{
              "contentType":"LOCKUP_CONTENT_TYPE_VIDEO","contentId":"liveliveliv",
              "contentImage":{"thumbnailViewModel":{"overlays":[$overlay]}},
              "metadata":{"lockupMetadataViewModel":{"title":{"content":"Guess the Face LIVE! #asmr"},
                "image":{"decoratedAvatarViewModel":{"rendererContext":{"commandContext":{"onTap":{"innertubeCommand":{"browseEndpoint":{"browseId":"UCfoilpop"}}}}}}},
                "metadata":{"contentMetadataViewModel":{"metadataRows":[
                  {"metadataParts":[{"text":{"content":"Foil Pop ASMR"}}]},
                  {"metadataParts":[$stats]}]}}}}}}]}}}}}""",
        ).jsonObject
        val badge = """{"thumbnailOverlayBadgeViewModel":{"thumbnailBadges":[{"thumbnailBadgeViewModel":{"text":"LIVE","badgeStyle":"THUMBNAIL_OVERLAY_BADGE_STYLE_LIVE"}}]}}"""
        val viewers = """{"text":{"content":"0 watching"}}"""
        val live = InnertubeParse.related(card(badge, viewers)).single()
        assertTrue(live.liveNow)
        assertEquals("UCfoilpop", live.authorId)
        assertEquals(0L, live.viewCount)
        assertEquals("0 watching", live.viewCountText)
        // The viewers alone are enough when the badge is somewhere else again.
        assertTrue(InnertubeParse.related(card("", """{"text":{"content":"57 watching"}}""")).single().liveNow)
        // A video with a clock badge and views is a video.
        val plain = InnertubeParse.related(card("""{"thumbnailBottomOverlayViewModel":{"badges":[{"thumbnailBadgeViewModel":{"text":"4:39","badgeStyle":"THUMBNAIL_OVERLAY_BADGE_STYLE_DEFAULT"}}]}}""", """{"text":{"content":"1.2K views"}},{"text":{"content":"3 days ago"}}""")).single()
        assertFalse(plain.liveNow)
        assertEquals(1200L, plain.viewCount)
        assertEquals(279, plain.lengthSeconds)
    }

    @Test fun `a count text is read in its compact and plain forms`() {
        assertEquals(444_000L, InnertubeParse.countOf("444K views"))
        assertEquals(1_100_000_000L, InnertubeParse.countOf("1.1B"))
        assertEquals(1234L, InnertubeParse.countOf("1,234 views"))
        assertEquals(1234L, InnertubeParse.countOf("1.234 visualizzazioni"))
        assertEquals(1_200_000L, InnertubeParse.countOf("1,2 Mln di visualizzazioni"))
        assertEquals(66L, InnertubeParse.countOf("66 watching"))
        assertEquals(0L, InnertubeParse.countOf("No views"))
        assertEquals(0L, InnertubeParse.countOf("Nessuna visualizzazione"))
        assertEquals(null, InnertubeParse.countOf("Streamed"))
        assertEquals(null, InnertubeParse.countOf(""))
        assertEquals(null, InnertubeParse.countOf(null))
    }

    @Test fun `a card carries the stills the app loads through its instance`() {
        val first = InnertubeParse.related(answer("innertube-next.json")).first()
        assertEquals("/vi/C6Vwl8bD33s/maxres.jpg", Thumbs.best(first.videoThumbnails, "https://yt.example")?.removePrefix("https://yt.example"))
        assertTrue(first.authorThumbnails.isNotEmpty())
    }

    @Test fun `a search answer is its video results`() {
        val list = InnertubeParse.search(answer("innertube-search.json"))
        assertEquals(4, list.size)
        val first = list.first()
        assertEquals("vEg5tEG0kSw", first.videoId)
        assertEquals("EVERY Grand Prix Highlight Of The 2026 F1 Season", first.title)
        assertEquals("FORMULA 1", first.author)
        assertEquals("UCB_qr75-ydFVKSF9Dmo6izg", first.authorId)
        assertEquals(11084, first.lengthSeconds)
        assertEquals("942K", first.viewCountText)
        assertEquals("7 days ago", first.publishedText)
    }

    @Test fun `a channel's videos take the channel's name and id`() {
        val list = InnertubeParse.channel(answer("innertube-channel-videos.json"), "UCuAXFkgsw1L7xaCfnd5JJOw", short = false)
        assertEquals(listOf("4uPCwfHYAlk", "PXC_PYeB6F8", "LaOUkDBDjW8", "wvr7-pDJUOA"), list.map { it.videoId })
        assertTrue(list.all { it.authorId == "UCuAXFkgsw1L7xaCfnd5JJOw" && it.author == "Rick Astley" })
        assertEquals(277, list.first().lengthSeconds)
        assertEquals("28K", list.first().viewCountText)
        assertEquals("3 weeks ago", list.first().publishedText)
    }

    @Test fun `a channel's Shorts are Shorts without a length`() {
        val list = InnertubeParse.channel(answer("innertube-channel-shorts.json"), "UCB_qr75-ydFVKSF9Dmo6izg", short = true)
        assertEquals(listOf("gdE9a74zB54", "Z31BHwUlnVg", "js5JJsDLb-U", "BsLbTRojpmo"), list.map { it.videoId })
        assertTrue(list.all { it.isShort && it.lengthSeconds == 0 })
        assertEquals("97K", list.first().viewCountText)
        assertEquals("UCB_qr75-ydFVKSF9Dmo6izg", list.first().authorId)
    }

    /** Lists whose YouTube answers `/browse` by what the request asks for; [asked] keeps the bodies. */
    private fun browsing(asked: MutableList<String> = ArrayList(), answer: (body: String) -> String) = InnertubeLists(object : Fetcher {
        override fun open(url: String, headers: Map<String, String>, body: ByteArray?, method: String?): Response {
            val text = body?.toString(Charsets.UTF_8).orEmpty()
            val reply = if (url.contains("sw.js_data")) SW_DATA else if (!url.contains("/browse")) "{}" else { asked += text; answer(text) }
            return Response.Builder().request(Request.Builder().url(url).build()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(reply.toResponseBody("application/json".toMediaType())).build()
        }
    })

    // Recorded on 2026-12-25 and cut to three cards a page; the tokens are replaced by words.
    private fun shorts(body: String) = Fixtures.text(when {
        body.contains("\"continuation\":\"NEWEST-2\"") -> "innertube-channel-shorts-next.json"
        body.contains("\"continuation\":\"CHIP-1\"") -> "innertube-channel-shorts-popular.json"
        body.contains("\"browseId\":\"UCB_qr75-ydFVKSF9Dmo6izg\"") -> "innertube-channel-shorts-page.json"
        else -> error(body)
    })

    @Test fun `a channel's Shorts go on page after page under the channel's name`() {
        val lists = browsing(answer = ::shorts)
        val first = lists.channelShorts("UCB_qr75-ydFVKSF9Dmo6izg", ChannelSort.Newest, null)
        assertEquals(3, first.items.size)
        assertEquals("the end of the grid, not a panel's", "NEWEST-2", first.next)
        val second = lists.channelShorts("UCB_qr75-ydFVKSF9Dmo6izg", ChannelSort.Newest, first.next)
        assertEquals(3, second.items.size)
        assertEquals("NEWEST-3", second.next)
        (first.items + second.items).let { all ->
            assertEquals(6, all.map { it.videoId }.toSet().size)
            assertTrue(all.all { it.isShort && it.author == "FORMULA 1" && it.authorId == "UCB_qr75-ydFVKSF9Dmo6izg" && it.viewCount!! > 0 })
        }
    }

    @Test fun `the popular Shorts are asked for with the tab's second chip`() {
        val asked = ArrayList<String>()
        val page = browsing(asked, ::shorts).channelShorts("UCB_qr75-ydFVKSF9Dmo6izg", ChannelSort.Popular, null)
        assertEquals(2, asked.size)
        assertEquals("-GuhfG8AwzQ", page.items.first().videoId)
        assertEquals(36_000_000L, page.items.first().viewCount)
        assertEquals("POPULAR-2", page.next)
    }

    @Test fun `a tab of a single page has no chips and is put in order here`() {
        fun card(id: String, views: String) = """{"richItemRenderer":{"content":{"shortsLockupViewModel":{"entityId":"shorts-shelf-item-$id",
            "overlayMetadata":{"primaryText":{"content":"$id"},"secondRow":{"metadataParts":[{"text":{"content":"$views views"}}]}}}}}}"""
        val lists = browsing { """{"contents":{"twoColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"content":{"richGridRenderer":{"contents":[${card("new", "10")},${card("mid", "3K")},${card("old", "200")}]}}}}]}}}""" }
        fun ids(sort: ChannelSort) = lists.channelShorts("UC1", sort, null).also { assertEquals(null, it.next) }.items.map { it.videoId }
        assertEquals(listOf("new", "mid", "old"), ids(ChannelSort.Newest))
        assertEquals(listOf("mid", "old", "new"), ids(ChannelSort.Popular))
        assertEquals(listOf("old", "mid", "new"), ids(ChannelSort.Oldest))
    }

    @Test fun `an answer without lists is an empty list`() {
        assertTrue(InnertubeParse.related(JsonObject(emptyMap())).isEmpty())
        assertTrue(InnertubeParse.search(JsonObject(emptyMap())).isEmpty())
    }

    @Test fun `clock text is read as seconds`() {
        assertEquals(3695, InnertubeParse.seconds("1:01:35"))
        assertEquals(279, InnertubeParse.seconds("4:39"))
        assertEquals(null, InnertubeParse.seconds("LIVE"))
        assertEquals(null, InnertubeParse.seconds("12"))
        assertEquals(null, InnertubeParse.seconds(null))
    }

    @Test fun `a request is a post to youtubei with the session's context and the asked fields`() {
        val seen = ArrayList<Pair<String, String>>()
        val fetcher = object : Fetcher {
            override fun open(url: String, headers: Map<String, String>, body: ByteArray?, method: String?): Response {
                seen += url to (body?.toString(Charsets.UTF_8) ?: "")
                val text = when {
                    url.contains("sw.js_data") -> SW_DATA
                    else -> Fixtures.text("innertube-next.json")
                }
                return Response.Builder().request(Request.Builder().url(url).build()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body(text.toResponseBody("application/json".toMediaType())).build()
            }
        }
        val list = InnertubeLists(fetcher).related("dQw4w9WgXcQ")
        assertEquals(4, list.size)
        val (url, body) = seen.last()
        assertTrue(url, url.startsWith("https://www.youtube.com/youtubei/v1/next?"))
        assertTrue(body, body.contains("\"videoId\":\"dQw4w9WgXcQ\"") && body.contains("\"clientName\":\"WEB\""))
    }

    private companion object {
        /** `/sw.js_data` with only the cells a session reads: visitor data at 13, client version at 16. */
        val SW_DATA: String = run {
            val device = MutableList<Any?>(120) { null }
            device[0] = "en"; device[13] = "VISITOR"; device[16] = "2.20261210.01.00"; device[79] = "Europe/Rome"
            fun json(v: Any?): String = when (v) { null -> "null"; is String -> "\"$v\""; is List<*> -> v.joinToString(",", "[", "]") { json(it) }; else -> "$v" }
            ")]}'\n" + json(listOf(listOf(null, null, listOf(listOf(device)))))
        }
    }
}
