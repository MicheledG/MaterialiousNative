package it.micheledg.materialious.app.playback

import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.ExtractorsFactory
import it.micheledg.materialious.sabr.TrackType

/**
 * Builds the Media3 source for a [SabrSession]: the audio and the video track, each a progressive
 * source over a [SabrDataSource], merged. Call again after [SabrSession.switchVideo] with the
 * generation it returned.
 */
object SabrMediaSource {
    fun create(session: SabrSession, videoId: String, durationMs: Long, generation: Int = session.currentGeneration()): MediaSource {
        fun track(type: TrackType): MediaSource {
            val extractors = ExtractorsFactory { arrayOf(SabrMp4Extractor(durationMs * 1000)) }
            return ProgressiveMediaSource.Factory(SabrDataSource.Factory(session, type, generation), extractors)
                // The session paces the download by the playhead, so the loader is never paused half way
                // through a segment to wait for the player's load control.
                .setContinueLoadingCheckIntervalBytes(Int.MAX_VALUE)
                .createMediaSource(MediaItem.fromUri("sabr://$videoId/${type.name.lowercase()}"))
        }
        return MergingMediaSource(track(TrackType.AUDIO), track(TrackType.VIDEO))
    }
}
