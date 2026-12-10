package it.micheledg.materialious.player.playback

import androidx.media3.common.MimeTypes
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.PositionHolder
import androidx.media3.test.utils.FakeExtractorInput
import androidx.media3.test.utils.FakeExtractorOutput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private fun webm(name: String): ByteArray =
    SabrMatroskaExtractorTest::class.java.getResourceAsStream("/fixtures/webm/$name")!!.use { it.readBytes() }

/** VP9 and Opus travel as WebM: header once, then one cluster per segment. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SabrMatroskaExtractorTest {
    private fun drain(extractor: Extractor, bytes: ByteArray) {
        val input = FakeExtractorInput.Builder().setData(bytes).build()
        val holder = PositionHolder()
        while (extractor.read(input, holder) != Extractor.RESULT_END_OF_INPUT) {
            // keep reading
        }
    }

    @Test
    fun `the video header and clusters give a VP9 track and a seekable stream`() {
        val extractor = SabrMatroskaExtractor(durationUs = 10_000_000)
        val output = FakeExtractorOutput()
        extractor.init(output)
        drain(extractor, webm("video-init.webm") + webm("video-seg1.webm") + webm("video-seg2.webm"))

        assertTrue(output.seekMap!!.isSeekable)
        assertEquals(10_000_000, output.seekMap!!.durationUs)
        assertEquals(6_000L, SabrPosition.timeMs(output.seekMap!!.getSeekPoints(6_000_000).first.position))
        val track = output.trackOutputs.valueAt(0)
        assertEquals(MimeTypes.VIDEO_VP9, track.lastFormat!!.sampleMimeType)
        assertEquals(160, track.lastFormat!!.width)
        // Two clusters of about 2 s at 25 fps.
        assertTrue("samples: ${track.sampleCount}", track.sampleCount in 90..110)
    }

    @Test
    fun `after a seek the next cluster continues without a second header`() {
        val extractor = SabrMatroskaExtractor(durationUs = 10_000_000)
        val output = FakeExtractorOutput()
        extractor.init(output)
        drain(extractor, webm("video-init.webm") + webm("video-seg1.webm"))
        val track = output.trackOutputs.valueAt(0)
        val before = track.sampleCount

        val point = output.seekMap!!.getSeekPoints(6_000_000).first
        extractor.seek(point.position, point.timeUs)
        drain(extractor, webm("video-seg4.webm"))
        assertTrue(track.sampleCount > before)
        assertTrue("first new sample at about 6 s, was ${track.getSampleTimeUs(before)}", track.getSampleTimeUs(before) in 5_900_000..6_200_000)
    }

    @Test
    fun `an Opus track is read`() {
        val extractor = SabrMatroskaExtractor(durationUs = 10_000_000)
        val output = FakeExtractorOutput()
        extractor.init(output)
        drain(extractor, webm("audio-init.webm") + webm("audio-seg1.webm"))
        val track = output.trackOutputs.valueAt(0)
        assertEquals(MimeTypes.AUDIO_OPUS, track.lastFormat!!.sampleMimeType)
        assertTrue(track.sampleCount > 50)
    }
}
