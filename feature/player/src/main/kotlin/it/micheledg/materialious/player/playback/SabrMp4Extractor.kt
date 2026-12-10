package it.micheledg.materialious.player.playback

import androidx.media3.common.C
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SeekPoint
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.mp4.FragmentedMp4Extractor
import androidx.media3.extractor.text.SubtitleParser

/**
 * A container extractor with a seek map that fits a SABR stream. The stream has no index (no sidx,
 * no cues), so the stock extractors report it unseekable and the player would restart at 0 on every
 * seek. Here a seek to time T gives the position [SabrPosition.forTimeUs] names; the data source
 * starts a new epoch at T and delivers segments from the one that contains it.
 */
open class SabrSeekableExtractor(private val delegate: Extractor, private val durationUs: Long) : Extractor {
    override fun sniff(input: ExtractorInput): Boolean = delegate.sniff(input)

    override fun init(output: ExtractorOutput) {
        delegate.init(object : ExtractorOutput {
            override fun track(id: Int, type: Int): TrackOutput = output.track(id, type)
            override fun endTracks() = output.endTracks()
            override fun seekMap(seekMap: SeekMap) {
                output.seekMap(SabrSeekMap(durationUs))
            }
        })
    }

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int = delegate.read(input, seekPosition)

    override fun seek(position: Long, timeUs: Long) = delegate.seek(position, timeUs)

    override fun release() = delegate.release()

    override fun getUnderlyingImplementation(): Extractor = delegate

    class SabrSeekMap(private val durationUs: Long) : SeekMap {
        override fun isSeekable(): Boolean = true
        override fun getDurationUs(): Long = if (durationUs > 0) durationUs else C.TIME_UNSET
        override fun getSeekPoints(timeUs: Long): SeekMap.SeekPoints {
            val ms = maxOf(0, timeUs) / 1000
            return SeekMap.SeekPoints(SeekPoint(ms * 1000, SabrPosition.forTimeUs(timeUs)))
        }
    }
}

/** H.264 and AAC: fragmented MP4. */
class SabrMp4Extractor(durationUs: Long) : SabrSeekableExtractor(FragmentedMp4Extractor(SubtitleParser.Factory.UNSUPPORTED, 0), durationUs)

/**
 * VP9 and Opus: WebM (Matroska) clusters. The header's SeekHead names a Cues element that SABR
 * never delivers, so the extractor must not seek for it.
 */
class SabrMatroskaExtractor(durationUs: Long) :
    SabrSeekableExtractor(MatroskaExtractor(SubtitleParser.Factory.UNSUPPORTED, MatroskaExtractor.FLAG_DISABLE_SEEK_FOR_CUES), durationUs)
