package it.micheledg.materialious.player.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.DataSpec
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.PositionHolder
import androidx.media3.test.utils.FakeExtractorOutput
import it.micheledg.materialious.sabr.TrackType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SabrMp4ExtractorTest {
    private val server = FakeSabrServer(perRequest = 5)
    private val session = SabrSession(testConfig(), server, testTokens()).also { it.start() }

    @After
    fun tearDown() = session.close()

    private fun drain(extractor: SabrMp4Extractor, source: SabrDataSource, positionMs: Long) {
        val spec = DataSpec.Builder().setUri(Uri.parse("sabr://x/video")).setPosition(SabrPosition.forTimeUs(positionMs * 1000)).build()
        val length = source.open(spec)
        val input = DefaultExtractorInput(source, spec.position, length)
        val holder = PositionHolder()
        while (extractor.read(input, holder) != androidx.media3.extractor.Extractor.RESULT_END_OF_INPUT) {
            // keep reading
        }
        source.close()
    }

    @Test
    fun `reports a seekable stream with the player's duration, and the video track`() {
        val extractor = SabrMp4Extractor(durationUs = 10_000_000)
        val output = FakeExtractorOutput()
        extractor.init(output)
        val factory = SabrDataSource.Factory(session, TrackType.VIDEO, session.currentGeneration())
        drain(extractor, factory.createDataSource() as SabrDataSource, 0)

        val seekMap = output.seekMap
        assertNotNull(seekMap)
        assertTrue(seekMap!!.isSeekable)
        assertEquals(10_000_000, seekMap.durationUs)
        val point = seekMap.getSeekPoints(6_000_000).first
        assertEquals(6_000_000, point.timeUs)
        assertEquals(6_000L, SabrPosition.timeMs(point.position))

        assertEquals(1, output.numberOfTracks)
        val track = output.trackOutputs.valueAt(0)
        assertEquals(MimeTypes.VIDEO_H264, track.lastFormat!!.sampleMimeType)
        assertEquals(160, track.lastFormat!!.width)
        assertEquals(250, track.sampleCount)
        assertEquals(0L, track.getSampleTimeUs(0))
    }

    @Test
    fun `a seek continues from the segment at the target without a second header`() {
        val extractor = SabrMp4Extractor(durationUs = 10_000_000)
        val output = FakeExtractorOutput()
        extractor.init(output)
        val factory = SabrDataSource.Factory(session, TrackType.VIDEO, session.currentGeneration())
        val source = factory.createDataSource() as SabrDataSource
        drain(extractor, source, 0)
        val track = output.trackOutputs.valueAt(0)
        val before = track.sampleCount

        val point = output.seekMap!!.getSeekPoints(6_000_000).first
        extractor.seek(point.position, point.timeUs)
        // The session starts a new epoch where the reader opens.
        drain(extractor, factory.createDataSource() as SabrDataSource, SabrPosition.timeMs(point.position))
        // Segments 4 and 5 (6 s to 10 s): 100 more samples, the first at 6 s.
        assertEquals(before + 100, track.sampleCount)
        assertEquals(6_000_000L, track.getSampleTimeUs(before))
        assertTrue(track.getSampleTimeUs(track.sampleCount - 1) < C.MICROS_PER_SECOND * 10)
    }
}
