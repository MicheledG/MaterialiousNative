package it.micheledg.materialious.player.playback

import it.micheledg.materialious.network.BackendClient
import it.micheledg.materialious.network.NsigResult
import it.micheledg.materialious.network.NsigSolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** The loader on saved player responses: format choice, ladder and the fallback to a manifest. */
class VideoLoaderReplayTest {
    private val loader = VideoLoader(
        BackendClient("http://localhost"),
        nsig = NsigSolver { _, values -> NsigResult(values.associateWith { "solved" }, 20000) },
    )

    private fun format(itag: Int, mime: String, height: Int = 0, bitrate: Int = 1000, extra: String = "") =
        """{"itag":$itag,"mimeType":"${mime.replace("\"", "\\\"")}","bitrate":$bitrate,"averageBitrate":$bitrate,"width":${height * 16 / 9},"height":$height,"fps":30,"lastModified":"1757340302000000","approxDurationMs":"60000"$extra}"""

    private fun response(streaming: String, status: String = "OK", extra: String = "") = ReplayedPlayer(
        """{"playabilityStatus":{"status":"$status","reason":"nope"},"videoDetails":{"title":"A talk","lengthSeconds":"60","shortDescription":"0:00 a\n0:30 b\n1:00 c"},
           "playerConfig":{"mediaCommonConfig":{"mediaUstreamerRequestConfig":{"videoPlaybackUstreamerConfig":"CQk"}}},
           "streamingData":$streaming $extra}""",
        "2.20261206.00.00", "visitor", null, null, "abcd1234",
    )

    private val sabr = """{"serverAbrStreamingUrl":"https://r1.googlevideo.com/videoplayback?sabr=1&n=abc","adaptiveFormats":[
        ${format(140, "audio/mp4; codecs=\"mp4a.40.2\"")},
        ${format(251, "audio/webm; codecs=\"opus\"", bitrate = 130000)},
        ${format(137, "video/mp4; codecs=\"avc1.640028\"", 1080, 4_000_000)},
        ${format(136, "video/mp4; codecs=\"avc1.4d401f\"", 720, 2_000_000)},
        ${format(247, "video/webm; codecs=\"vp09.00.40.08\"", 720, 1_500_000)},
        ${format(244, "video/webm; codecs=\"vp09.00.30.08\"", 480, 600_000)},
        ${format(398, "video/mp4; codecs=\"av01.0.08M.08\"", 720, 900_000)}]}"""

    @Test
    fun `a SABR response gives a ladder with one format per height, H264 first, and no AV1`() {
        val video = loader.load("v", replay = response(sabr))
        val playback = video.playback as Playback.Sabr
        assertEquals(listOf(1080, 720, 480), playback.ladder.map { it.height })
        assertEquals(listOf(137, 136, 244), playback.ladder.map { it.itag })
        // Auto starts at 720 or lower, H.264 and AAC.
        assertEquals(136, playback.video.itag)
        assertEquals(140, playback.audio.itag)
        assertEquals("A talk", video.title)
        assertEquals(60_000, video.durationMs)
        playback.session.close()
    }

    @Test
    fun `Opus and VP9 are chosen when preferred`() {
        val prefs = it.micheledg.materialious.sabr.FormatPreferences(720, listOf("vp09", "avc1"), listOf("opus", "mp4a"))
        val playback = loader.load("v", replay = response(sabr), preferences = prefs).playback as Playback.Sabr
        assertEquals(251, playback.audio.itag)
        assertEquals(247, playback.video.itag)
        playback.session.close()
    }

    @Test
    fun `a response without SABR formats plays its manifest, HLS before DASH`() {
        val both = response("""{"hlsManifestUrl":"https://manifest.googlevideo.com/api/manifest/hls_variant/x","dashManifestUrl":"https://manifest.googlevideo.com/api/manifest/dash/x"}""")
        val m = loader.load("v", replay = both).playback as Playback.Manifest
        assertEquals(ManifestKind.HLS, m.kind)
        val dash = loader.load("v", replay = response("""{"dashManifestUrl":"https://manifest.googlevideo.com/api/manifest/dash/x"}""")).playback as Playback.Manifest
        assertEquals(ManifestKind.DASH, dash.kind)
    }

    @Test
    fun `a live video plays its HLS manifest even when SABR formats exist`() {
        val live = response(sabr.removeSuffix("}") + ""","hlsManifestUrl":"https://manifest.googlevideo.com/hls"}""").let {
            ReplayedPlayer(it.responseText.replace("\"lengthSeconds\":\"60\"", "\"lengthSeconds\":\"0\",\"isLive\":true"), it.clientVersion, it.visitorData, null, null, it.playerId)
        }
        val video = loader.load("v", replay = live)
        assertTrue(video.isLive)
        assertTrue(video.playback is Playback.Manifest)
    }

    @Test
    fun `a refusal becomes a failure with a kind`() {
        try {
            loader.load("v", replay = response("""{}""", status = "LOGIN_REQUIRED"))
            fail("expected a failure")
        } catch (e: PlayerFailure) {
            assertEquals(PlayerFailure.Kind.BOT_CHECK, e.kind)
        }
        try {
            loader.load("v", replay = response("""{}""", status = "UNPLAYABLE"))
            fail("expected a failure")
        } catch (e: PlayerFailure) {
            assertEquals(PlayerFailure.Kind.UNAVAILABLE, e.kind)
        }
    }

    @Test
    fun `caption tracks and the spoken language come from the response`() {
        val captions = ""","captions":{"playerCaptionsTracklistRenderer":{"captionTracks":[
            {"baseUrl":"https://www.youtube.com/api/timedtext?v=v&lang=en","name":{"simpleText":"English"},"languageCode":"en","isTranslatable":true},
            {"baseUrl":"https://www.youtube.com/api/timedtext?v=v&lang=en&kind=asr","name":{"simpleText":"English (auto-generated)"},"languageCode":"en","kind":"asr","isTranslatable":true}],
            "translationLanguages":[{"languageCode":"it"}]}}"""
        val video = loader.load("v", replay = response(sabr, extra = captions))
        assertEquals(2, video.captionTracks.size)
        assertEquals(listOf(false, true), video.captionTracks.map { it.isAuto })
        assertEquals("en", video.spokenLanguage)
        (video.playback as Playback.Sabr).session.close()
    }

    @Test
    fun `the scrubbed copy has no addresses or tokens`() {
        val video = loader.load("v", replay = response(sabr))
        assertTrue(!video.scrubbedResponse.contains("googlevideo.com/videoplayback"))
        assertTrue(!video.scrubbedResponse.contains("CQk"))
        assertTrue(!video.scrubbedResponse.contains("visitor"))
        (video.playback as Playback.Sabr).session.close()
    }
}
