package it.micheledg.materialious.player.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import it.micheledg.materialious.sabr.TrackType
import java.io.ByteArrayOutputStream
import java.io.IOException
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SabrDataSourceTest {
    private val server = FakeSabrServer(perRequest = 5)
    private val session = SabrSession(testConfig(), server, testTokens()).also { it.start() }

    @After
    fun tearDown() = session.close()

    private fun readAll(source: androidx.media3.datasource.DataSource): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(1000)
        while (true) {
            val n = source.read(buf, 0, buf.size)
            if (n == C.RESULT_END_OF_INPUT) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun spec(timeMs: Long) =
        DataSpec.Builder().setUri(Uri.parse("sabr://x/audio")).setPosition(SabrPosition.forTimeUs(timeMs * 1000)).build()

    @Test
    fun `positions name a time and round trip`() {
        assertEquals(0L, SabrPosition.forTimeUs(0))
        assertEquals(125_000L, SabrPosition.timeMs(SabrPosition.forTimeUs(125_000_000)))
        assertEquals(0L, SabrPosition.offset(SabrPosition.forTimeUs(125_000_000)))
        assertEquals(7L, SabrPosition.offset(SabrPosition.forTimeUs(125_000_000) + 7))
    }

    @Test
    fun `the first open serves the header then all segments, unknown length`() {
        val factory = SabrDataSource.Factory(session, TrackType.AUDIO, session.currentGeneration())
        val source = factory.createDataSource()
        assertEquals(C.LENGTH_UNSET.toLong(), source.open(spec(0)))
        val expected = ByteArrayOutputStream().apply {
            write(fixture("audio-init.mp4"))
            for (n in 1..5) write(fixture("audio-seg$n.m4s"))
        }.toByteArray()
        assertArrayEquals(expected, readAll(source))
        source.close()
    }

    @Test
    fun `a later open on the same media source serves segments without the header`() {
        val factory = SabrDataSource.Factory(session, TrackType.AUDIO, session.currentGeneration())
        val first = factory.createDataSource()
        first.open(spec(0))
        readAll(first)
        first.close()

        val second = factory.createDataSource()
        second.open(spec(4_000))
        val data = readAll(second)
        // From the segment that contains 4 s (the third), and no moov.
        assertArrayEquals(
            ByteArrayOutputStream().apply { for (n in 3..5) write(fixture("audio-seg$n.m4s")) }.toByteArray(),
            data,
        )
    }

    @Test
    fun `a byte offset inside a time cannot be resumed`() {
        val source = SabrDataSource.Factory(session, TrackType.AUDIO, session.currentGeneration()).createDataSource()
        try {
            source.open(DataSpec.Builder().setUri(Uri.parse("sabr://x/audio")).setPosition(SabrPosition.forTimeUs(0) + 100).build())
            fail("expected an IOException")
        } catch (e: IOException) {
            // expected
        }
    }
}
