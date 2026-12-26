package it.micheledg.materialious.data

import it.micheledg.materialious.network.BackendException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonObject
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class InvidiousApiTest {
    private lateinit var server: MockWebServer

    @Before fun start() { server = MockWebServer().also { it.start() } }
    @After fun stop() { server.shutdown() }

    private fun api(link: InvidiousAuth? = null, token: String? = "session", region: String? = null, lang: String? = null): HttpInvidiousApi {
        val origin = server.url("/").toString().trimEnd('/')
        return HttpInvidiousApi(InvidiousConfig(origin, origin, token, link, region, lang))
    }

    private fun json(name: String) = MockResponse().setBody(Fixtures.text(name)).setHeader("Content-Type", "application/json")

    @Test fun searchSendsFiltersAndParsesEveryKind() = runTest {
        server.enqueue(json("search-all.json"))
        val items = api(region = "IT", lang = "it").search("blender", SearchFilters(SearchType.All, SearchDate.Week, SearchDuration.Long, SearchSort.ViewCount), page = 2)
        val r = server.takeRequest()
        assertEquals("/api/v1/search", r.requestUrl!!.encodedPath)
        assertEquals("blender", r.requestUrl!!.queryParameter("q"))
        assertEquals("2", r.requestUrl!!.queryParameter("page"))
        assertEquals("week", r.requestUrl!!.queryParameter("date"))
        assertEquals("long", r.requestUrl!!.queryParameter("duration"))
        assertEquals("view_count", r.requestUrl!!.queryParameter("sort_by"))
        assertEquals("IT", r.requestUrl!!.queryParameter("region"))
        assertEquals("it", r.requestUrl!!.queryParameter("hl"))
        assertEquals("Bearer session", r.getHeader("Authorization"))
        assertTrue(items.any { it is SearchItem.Channel })
        assertTrue(items.any { it is SearchItem.Video })
        val video = items.filterIsInstance<SearchItem.Video>().first().video
        assertTrue(video.publishedText.isNotEmpty())
        assertTrue(video.published > 0)
    }

    @Test fun storyboardsAreReadFromTheStoryboardsEndpoint() = runTest {
        server.enqueue(MockResponse().setBody("""{"storyboards":[{"url":"/api/v1/storyboards/abc?width=160&height=90","templateUrl":"https://i.ytimg.com/sb/abc/storyboard3_L2/M${'$'}M.jpg?sigh=c","width":160,"height":90,"count":225,"interval":4000,"storyboardWidth":5,"storyboardHeight":5,"storyboardCount":9}]}"""))
        val levels = api().storyboards("abc")
        val r = server.takeRequest()
        assertEquals("/api/v1/storyboards/abc", r.requestUrl!!.encodedPath)
        assertEquals(1, levels.size)
        assertEquals(160, levels[0].width)
        assertEquals(4_000L, levels[0].intervalMs)
        assertEquals(5, levels[0].columns)
    }

    @Test fun defaultFiltersAddNoOptionalParameters() = runTest {
        server.enqueue(json("search-video.json"))
        api().search("kotlin", SearchFilters(SearchType.Video), 1)
        val url = server.takeRequest().requestUrl!!
        assertNull(url.queryParameter("date"))
        assertNull(url.queryParameter("duration"))
        assertNull(url.queryParameter("sort_by"))
        assertEquals("video", url.queryParameter("type"))
    }

    @Test fun bearerGoesOnlyToTheBackendOrigin() = runTest {
        server.enqueue(MockResponse().setBody("{\"suggestions\":[]}"))
        val other = HttpInvidiousApi(InvidiousConfig(server.url("/").toString().trimEnd('/'), "https://yt.elsewhere.example", "session"))
        other.suggestions("x")
        assertNull(server.takeRequest().getHeader("Authorization"))
    }

    @Test fun linkedSidIsSentAsCookieHeaderAndTokenAsBearer() = runTest {
        server.enqueue(MockResponse().setBody("[]"))
        api(InvidiousAuth("SID=abc")).personalPlaylists()
        val sid = server.takeRequest()
        assertEquals("SID=abc", sid.getHeader("X-Invidious-SID"))
        // The gate would hand the session bearer to Invidious, which refuses it (401): a SID goes alone.
        assertNull(sid.getHeader("Authorization"))

        server.enqueue(MockResponse().setBody("[]"))
        api(InvidiousAuth("tok")).personalPlaylists()
        assertEquals("Bearer tok", server.takeRequest().getHeader("Authorization"))
    }

    @Test fun authedCallWithoutALinkFailsBeforeTheNetwork() = runTest {
        try {
            api().personalPlaylists()
            fail()
        } catch (e: BackendException) {
            assertEquals(0, server.requestCount)
        }
    }

    @Test fun channelContentSkipsParseErrorsAndReadsContinuation() = runTest {
        server.enqueue(json("channel-shorts.json"))
        val page = api().channelVideos("UC1", ChannelTab.Shorts, ChannelSort.Popular, "tok")
        val url = server.takeRequest().requestUrl!!
        assertEquals("/api/v1/channels/UC1/shorts", url.encodedPath)
        assertEquals("tok", url.queryParameter("continuation"))
        assertEquals("popular", url.queryParameter("sort_by"))
        assertEquals(6, page.items.size)
        assertTrue(page.items.all { it.isShort })
    }

    @Test fun anInvidiousThatCannotParseShortsGivesAnEmptyListNotACrash() = runTest {
        // Recorded 2026-12-10: every item of /shorts was a parse-error ("Missing hash key: secondaryText").
        server.enqueue(json("channel-shorts-parse-errors.json"))
        assertTrue(api().channelVideos("UC1", ChannelTab.Shorts, ChannelSort.Newest, null).items.isEmpty())
    }

    @Test fun videosOfAChannelNameTheNextPage() = runTest {
        server.enqueue(json("channel-videos.json"))
        val page = api().channelVideos("UC1", ChannelTab.Videos, ChannelSort.Newest, null)
        assertEquals(8, page.items.size)
        assertTrue(page.next!!.isNotEmpty())
    }

    @Test fun commentsParse() = runTest {
        server.enqueue(json("comments.json"))
        val page = api().comments("aircAruvnKk", CommentSort.Top, null)
        assertEquals(9792, page.commentCount)
        assertEquals(8, page.comments.size)
        assertTrue(page.comments.first().likeCount > 0)
        assertTrue(page.continuation != null)
    }

    @Test fun playlistUsesTheAuthRouteOnlyWithALink() = runTest {
        server.enqueue(json("playlist.json"))
        api().playlist("PL1", 3)
        assertEquals("/api/v1/playlists/PL1", server.takeRequest().requestUrl!!.encodedPath)
        server.enqueue(json("playlist.json"))
        api(InvidiousAuth("SID=1")).playlist("PL1", 3)
        val r = server.takeRequest()
        assertEquals("/api/v1/auth/playlists/PL1", r.requestUrl!!.encodedPath)
        assertEquals("3", r.requestUrl!!.queryParameter("page"))
    }

    @Test fun playlistWritesUseTheDocumentedRoutes() = runTest {
        val a = api(InvidiousAuth("SID=1"))
        server.enqueue(MockResponse().setBody("{\"playlistId\":\"PLnew\"}"))
        assertEquals("PLnew", a.createPlaylist("Mix", PlaylistPrivacy.Unlisted))
        var r = server.takeRequest()
        assertEquals("POST", r.method)
        assertEquals("{\"title\":\"Mix\",\"privacy\":\"unlisted\"}", r.body.readUtf8())

        server.enqueue(MockResponse()); a.renamePlaylist("PL1", "New", PlaylistPrivacy.Private)
        r = server.takeRequest(); assertEquals("PATCH", r.method); assertEquals("/api/v1/auth/playlists/PL1", r.requestUrl!!.encodedPath)

        // A rename that does not name a privacy leaves it where it is on the server.
        server.enqueue(MockResponse()); a.renamePlaylist("PL1", "New", description = "About")
        r = server.takeRequest(); assertEquals("{\"title\":\"New\",\"description\":\"About\"}", r.body.readUtf8())

        server.enqueue(MockResponse()); a.addToPlaylist("PL1", "vid")
        r = server.takeRequest(); assertEquals("/api/v1/auth/playlists/PL1/videos", r.requestUrl!!.encodedPath); assertEquals("{\"videoId\":\"vid\"}", r.body.readUtf8())

        server.enqueue(MockResponse()); a.removeFromPlaylist("PL1", "idx9")
        r = server.takeRequest(); assertEquals("DELETE", r.method); assertEquals("/api/v1/auth/playlists/PL1/videos/idx9", r.requestUrl!!.encodedPath)

        server.enqueue(MockResponse()); a.deletePlaylist("PL1")
        assertEquals("DELETE", server.takeRequest().method)
    }

    @Test fun subscribeAndUnsubscribeGoToTheLink() = runTest {
        val a = api(InvidiousAuth("SID=1"))
        server.enqueue(MockResponse()); a.subscribe("UCx")
        var r = server.takeRequest(); assertEquals("POST", r.method); assertEquals("/api/v1/auth/subscriptions/UCx", r.requestUrl!!.encodedPath)
        server.enqueue(MockResponse()); a.unsubscribe("UCx")
        r = server.takeRequest(); assertEquals("DELETE", r.method)
    }

    @Test fun refusalCarriesTheStatus() = runTest {
        server.enqueue(MockResponse().setResponseCode(403))
        try { api().channel("UC1"); fail() } catch (e: BackendException) { assertEquals(403, e.code) }
    }

    @Test fun videoDetailsParse() {
        val v = Fixtures.video
        assertEquals("aircAruvnKk", v.videoId)
        assertEquals(425000, v.likeCount)
        assertEquals(8, v.recommendedVideos.size)
        // Invidious sends no date on related videos; the parser leaves them at zero.
        assertEquals(0, v.recommendedVideos.first().published)
        assertFalse(v.description.isEmpty())
    }

    @Test fun popularAndTrendingReadTheirOwnRoutes() = runTest {
        server.enqueue(MockResponse().setBody(Fixtures.element("video-details.json").jsonObject["recommendedVideos"].toString()))
        server.enqueue(MockResponse().setBody("[]"))
        assertEquals(8, api().popular().size)
        assertEquals("/api/v1/popular", server.takeRequest().requestUrl!!.encodedPath)
        assertEquals(0, api().trending().size)
        assertEquals("/api/v1/trending", server.takeRequest().requestUrl!!.encodedPath)
    }

    @Test fun popularSwitchedOffCarriesTheStatus() = runTest {
        server.enqueue(MockResponse().setResponseCode(403))
        try { api().popular(); fail() } catch (e: BackendException) { assertEquals(403, e.code) }
    }

    @Test fun anUnreadableRelatedItemDoesNotFailTheVideoPage() = runTest {
        val broken = Fixtures.text("video-details.json").replaceFirst("\"recommendedVideos\": [", "\"recommendedVideos\": [{\"videoId\": 5, \"lengthSeconds\": \"x\", \"title\": {\"a\": 1}},")
        server.enqueue(MockResponse().setBody(broken).setHeader("Content-Type", "application/json"))
        val v = api().video("aircAruvnKk")
        assertEquals("aircAruvnKk", v.videoId)
        assertEquals(8, v.recommendedVideos.size)
    }

    @Test fun fixturesParseIntoEveryKind() {
        assertEquals(9, Fixtures.searchAll.size)
        assertTrue(Fixtures.channel.tabs.contains("playlists"))
        assertEquals(8, Fixtures.playlist.videos.size)
        assertEquals("", Fixtures.playlist.videos.first().author)
        assertTrue(Fixtures.channelPlaylists.all { it.playlistId.startsWith("PL") })
        assertEquals(13, Fixtures.suggestions.size)
    }

    @Test fun aChannelLookupGivenUpIsNotOneThatFoundNothing() = kotlinx.coroutines.runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(okhttp3.mockwebserver.SocketPolicy.NO_RESPONSE))
        var answered = false
        val origin = server.url("/").toString().trimEnd('/')
        val impatient = okhttp3.OkHttpClient.Builder().readTimeout(java.time.Duration.ofSeconds(1)).retryOnConnectionFailure(false).build()
        val api = HttpInvidiousApi(InvidiousConfig(origin, origin, "session", null, null, null), impatient)
        val lookup = launch(kotlinx.coroutines.Dispatchers.Default) { api.resolveChannel("@someone"); answered = true }
        server.takeRequest()
        lookup.cancelAndJoin()
        assertFalse(answered)
    }

    @Test fun aChannelLookupThatDidNotReachTheServerIsAFailureAndARefusedOneFindsNothing() = kotlinx.coroutines.runBlocking {
        val origin = server.url("/").toString().trimEnd('/')
        val api = HttpInvidiousApi(InvidiousConfig(origin, origin, "session", null, null, null), okhttp3.OkHttpClient.Builder().retryOnConnectionFailure(false).build())
        for (code in listOf(400, 404, 500)) {
            server.enqueue(MockResponse().setResponseCode(code))
            assertEquals(null, api.resolveChannel("@someone"))
        }
        for (code in listOf(502, 503, 504)) {
            server.enqueue(MockResponse().setResponseCode(code))
            try { api.resolveChannel("@someone"); org.junit.Assert.fail("$code") } catch (e: it.micheledg.materialious.network.BackendException) { assertEquals(code, e.code) }
        }
        server.enqueue(MockResponse().setSocketPolicy(okhttp3.mockwebserver.SocketPolicy.DISCONNECT_AFTER_REQUEST))
        try { api.resolveChannel("@someone"); org.junit.Assert.fail("answered") } catch (_: java.io.IOException) {}
    }
}
