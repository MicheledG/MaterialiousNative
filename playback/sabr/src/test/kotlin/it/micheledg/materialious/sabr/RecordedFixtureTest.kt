package it.micheledg.materialious.sabr

import it.micheledg.materialious.sabr.proto.FormatInitializationMetadata
import it.micheledg.materialious.sabr.proto.MediaHeader
import it.micheledg.materialious.sabr.proto.NextRequestPolicy
import it.micheledg.materialious.sabr.proto.StreamProtectionStatus
import it.micheledg.materialious.sabr.proto.UmpPartId
import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Real answers recorded once from YouTube (credentials and signed values scrubbed). */
class RecordedFixtureTest {
    private fun resource(name: String) =
        RecordedFixtureTest::class.java.getResource("/fixtures/bbb/$name")!!.readText()

    private class RecordedPart(val type: Int, val data: ByteArray, val length: Int)

    private fun responses(): List<List<RecordedPart>> = resource("sabr-responses.jsonl").lines().filter { it.isNotBlank() }.map { line ->
        Json.parseToJsonElement(line).jsonObject["parts"]!!.jsonArray.map {
            val o = it.jsonObject
            RecordedPart(o["type"]!!.jsonPrimitive.int, Base64.getDecoder().decode(o["b64"]!!.jsonPrimitive.content), o["length"]!!.jsonPrimitive.int)
        }
    }

    @Test
    fun playerResponseParses() {
        val p = PlayerResponse.parse(resource("player-response.json"))
        assertEquals("OK", p.playabilityStatus)
        assertTrue(p.isUsable)
        assertEquals("aqz-KE-bpKQ", p.videoId)
        assertNotNull(p.ustreamerConfig)
        assertTrue(p.serverAbrStreamingUrl!!.contains("expire="))
    }

    @Test
    fun formatSelectionPicksStereoAacAndThirtyFpsH264() {
        val p = PlayerResponse.parse(resource("player-response.json"))
        val audio = FormatSelector.pickAudio(p.formats, FormatPreferences())!!
        val video = FormatSelector.pickVideo(p.formats, FormatPreferences())!!
        assertEquals(140, audio.itag)
        assertEquals(136, video.itag)
        assertTrue(video.height <= 720)
        assertTrue(video.fps <= 30)
    }

    @Test
    fun recordedPartsDecode() {
        val all = responses()
        assertTrue(all.isNotEmpty())
        val first = all.first()
        val statuses = all.flatten().filter { it.type == UmpPartId.STREAM_PROTECTION_STATUS }
            .map { StreamProtectionStatus.decode(it.data).status }
        assertTrue(statuses.isNotEmpty())
        assertTrue("protection must be accepted", statuses.all { it == 1 })

        val inits = first.filter { it.type == UmpPartId.FORMAT_INITIALIZATION_METADATA }.map { FormatInitializationMetadata.decode(it.data) }
        assertTrue(inits.isNotEmpty())
        assertTrue(inits.all { it.videoId == "aqz-KE-bpKQ" && it.mimeType.isNotEmpty() })

        val headers = first.filter { it.type == UmpPartId.MEDIA_HEADER }.map { MediaHeader.decode(it.data) }
        assertTrue(headers.isNotEmpty())
        assertTrue(headers.all { it.itag != 0 && it.videoId == "aqz-KE-bpKQ" })
        assertTrue(headers.any { it.isInitializationSegment })

        val policy = first.first { it.type == UmpPartId.NEXT_REQUEST_POLICY }
        assertNotNull(NextRequestPolicy.decode(policy.data))
        assertFalse(first.any { it.type == UmpPartId.SABR_ERROR })
    }
}
