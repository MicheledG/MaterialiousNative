package it.micheledg.materialious.app.link

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull

class YouTubeLinkTest {
    private val id = "dQw4w9WgXcQ"

    @Test fun watch() = assertEquals(YouTubeLink.Video(id), YouTubeLink.parse("https://www.youtube.com/watch?v=$id"))
    @Test fun mobileHost() = assertEquals(YouTubeLink.Video(id), YouTubeLink.parse("https://m.youtube.com/watch?v=$id&feature=share"))
    @Test fun musicHost() = assertEquals(YouTubeLink.Video(id), YouTubeLink.parse("https://music.youtube.com/watch?v=$id"))
    @Test fun short() = assertEquals(YouTubeLink.Video(id), YouTubeLink.parse("https://youtu.be/$id"))
    @Test fun shortWithTime() = assertEquals(YouTubeLink.Video(id, 42), YouTubeLink.parse("https://youtu.be/$id?t=42"))
    @Test fun startParameter() = assertEquals(YouTubeLink.Video(id, 90), YouTubeLink.parse("https://www.youtube.com/watch?v=$id&start=90"))
    @Test fun clockTime() = assertEquals(YouTubeLink.Video(id, 3723), YouTubeLink.parse("https://www.youtube.com/watch?v=$id&t=1h2m3s"))
    @Test fun secondsSuffix() = assertEquals(42, YouTubeLink.seconds("42s"))
    @Test fun minutesOnly() = assertEquals(120, YouTubeLink.seconds("2m"))
    @Test fun badTimeIsZero() { assertEquals(0, YouTubeLink.seconds("abc")); assertEquals(0, YouTubeLink.seconds("")); assertEquals(0, YouTubeLink.seconds(null)) }
    @Test fun shorts() = assertEquals(YouTubeLink.Video(id, short = true), YouTubeLink.parse("https://www.youtube.com/shorts/$id"))
    @Test fun live() = assertEquals(YouTubeLink.Video(id), YouTubeLink.parse("https://www.youtube.com/live/$id?feature=share"))
    @Test fun embed() = assertEquals(YouTubeLink.Video(id), YouTubeLink.parse("https://www.youtube-nocookie.com/embed/$id"))
    @Test fun videoWithList() = assertEquals(YouTubeLink.Video(id, 0, "PL123abc"), YouTubeLink.parse("https://www.youtube.com/watch?v=$id&list=PL123abc"))
    @Test fun playlist() = assertEquals(YouTubeLink.Playlist("PL123abc"), YouTubeLink.parse("https://www.youtube.com/playlist?list=PL123abc"))
    @Test fun embedPlaylist() = assertEquals(YouTubeLink.Playlist("PL123abc"), YouTubeLink.parse("https://www.youtube.com/embed/videoseries?list=PL123abc"))
    @Test fun handle() = assertEquals(YouTubeLink.ChannelPath("@some.one"), YouTubeLink.parse("https://www.youtube.com/@some.one/videos"))
    @Test fun channelId() = assertEquals(YouTubeLink.Channel("UC" + "a".repeat(22)), YouTubeLink.parse("https://www.youtube.com/channel/UC" + "a".repeat(22)))
    @Test fun customName() = assertEquals(YouTubeLink.ChannelPath("c/Name"), YouTubeLink.parse("https://www.youtube.com/c/Name"))
    @Test fun legacyUser() = assertEquals(YouTubeLink.ChannelPath("user/Name"), YouTubeLink.parse("https://youtube.com/user/Name"))
    @Test fun otherHost() = assertNull(YouTubeLink.parse("https://example.com/watch?v=$id"))
    @Test fun lookalikeHost() = assertNull(YouTubeLink.parse("https://youtube.com.evil.test/watch?v=$id"))
    @Test fun badVideoId() = assertNull(YouTubeLink.parse("https://www.youtube.com/watch?v=short"))
    @Test fun notHttp() = assertNull(YouTubeLink.parse("ftp://www.youtube.com/watch?v=$id"))
    @Test fun noPath() = assertNull(YouTubeLink.parse("https://www.youtube.com/"))
    @Test fun sharedText() = assertEquals(YouTubeLink.Video(id, 5), YouTubeLink.fromText("Look at this https://youtu.be/$id?t=5."))
    @Test fun sharedTextWithoutLink() = assertNull(YouTubeLink.fromText("no link, see https://example.com"))
    @Test fun nullText() = assertNull(YouTubeLink.fromText(null))
    @Test fun searchResults() = assertEquals(YouTubeLink.Search("synth repair"), YouTubeLink.parse("https://www.youtube.com/results?search_query=synth+repair"))
    @Test fun searchResultsEncoded() = assertEquals(YouTubeLink.Search("caf\u00e9 \u00e0"), YouTubeLink.parse("https://m.youtube.com/results?search_query=caf%C3%A9+%C3%A0&sp=EgIQAQ%253D%253D"))
    @Test fun searchWithoutQuery() = assertNull(YouTubeLink.parse("https://www.youtube.com/results"))
    @Test fun searchWithBlankQuery() = assertNull(YouTubeLink.parse("https://www.youtube.com/results?search_query=+"))
    @Test fun hashtag() = assertEquals(YouTubeLink.Search("#synth"), YouTubeLink.parse("https://www.youtube.com/hashtag/synth"))
    @Test fun playlistOfVideoKeepsTheList() = assertEquals(YouTubeLink.Video(id, 0, "PLabc123"), YouTubeLink.parse("https://www.youtube.com/watch?v=$id&list=PLabc123"))
}
