package it.micheledg.materialious.player.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import it.micheledg.materialious.sabr.TrackType
import java.io.IOException

/**
 * Where a track's byte stream starts, as a [DataSpec] position: the media time in milliseconds in
 * the high bits, the byte offset within that start in the low 36 bits. The fragmented MP4 stream a
 * [SabrDataSource] serves has no real byte positions (segments are fetched by time), so the
 * extractor's seek map hands out positions that name a time, and an open at one starts a new epoch
 * of the [SabrSession] there.
 */
object SabrPosition {
    private const val OFFSET_BITS = 36
    private const val OFFSET_MASK = (1L shl OFFSET_BITS) - 1

    fun forTimeUs(timeUs: Long): Long = (timeUs / 1000) shl OFFSET_BITS
    fun timeMs(position: Long): Long = position ushr OFFSET_BITS
    fun offset(position: Long): Long = position and OFFSET_MASK
}

/**
 * Serves one track of a [SabrSession] as a fragmented MP4 stream: the initialization segment (once
 * per media source), then the media segments in the order the server delivered them. The length is
 * unknown. Reads block until the pump has the next segment, and fail with an [IOException] when the
 * loader is cancelled (interrupted) or the epoch is replaced.
 */
class SabrDataSource(
    private val session: SabrSession,
    private val track: TrackType,
    private val generation: Int,
    private val headerServed: HeaderServed,
) : BaseDataSource(/* isNetwork = */ true) {
    /** Shared by the data sources of one media source: the extractor needs the container header once. */
    class HeaderServed {
        @Volatile
        var value = false
    }

    private var uri: Uri? = null
    private var epoch = -1
    private var needHeader = false
    private var current: ByteArray? = null
    private var currentPos = 0
    private var offset = 0L
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        uri = dataSpec.uri
        val position = dataSpec.position
        val resumeOffset = SabrPosition.offset(position)
        if (resumeOffset != 0L) {
            // A load that failed half way and restarts where it stopped cannot be honoured: segments
            // are fetched by time, not by byte.
            throw IOException("Cannot resume a SABR stream at byte $resumeOffset")
        }
        epoch = session.openStream(track, generation, SabrPosition.timeMs(position))
        needHeader = !headerServed.value
        current = null
        currentPos = 0
        offset = 0
        opened = true
        transferStarted(dataSpec)
        return C.LENGTH_UNSET.toLong()
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        while (true) {
            val data = current
            if (data != null && currentPos < data.size) {
                val n = minOf(length, data.size - currentPos)
                System.arraycopy(data, currentPos, buffer, offset, n)
                currentPos += n
                this.offset += n
                bytesTransferred(n)
                return n
            }
            if (needHeader) {
                current = session.awaitInit(track, epoch)
                currentPos = 0
                needHeader = false
                headerServed.value = true
                continue
            }
            val segment = session.awaitSegment(track, epoch)
            if (segment == null) {
                session.note("$track reader hit the end of the stream")
                return C.RESULT_END_OF_INPUT
            }
            current = segment.data
            currentPos = 0
        }
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        current = null
        if (opened) {
            opened = false
            transferEnded()
        }
        uri = null
    }

    class Factory(
        private val session: SabrSession,
        private val track: TrackType,
        private val generation: Int,
    ) : DataSource.Factory {
        private val headerServed = HeaderServed()
        override fun createDataSource(): DataSource = SabrDataSource(session, track, generation, headerServed)
    }
}
