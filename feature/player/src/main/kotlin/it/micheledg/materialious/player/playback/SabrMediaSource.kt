package it.micheledg.materialious.player.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.ExtractorsFactory
import it.micheledg.materialious.sabr.SabrFormat
import it.micheledg.materialious.sabr.TrackType

/**
 * Builds the Media3 source for a [SabrSession]: the audio and the video track, each a progressive
 * source over a [SabrDataSource], merged. Call again after [SabrSession.switchVideo] with the
 * generation it returned.
 */
object SabrMediaSource {
    fun create(
        session: SabrSession,
        videoId: String,
        durationMs: Long,
        video: SabrFormat,
        audio: SabrFormat,
        generation: Int = session.currentGeneration(),
        title: String? = null,
        metadata: MediaMetadata = MediaMetadata.Builder().setTitle(title).build(),
    ): MediaSource {
        fun track(type: TrackType, format: SabrFormat): MediaSource {
            val extractors = ExtractorsFactory {
                arrayOf(if (format.mimeType.contains("webm")) SabrMatroskaExtractor(durationMs * 1000) else SabrMp4Extractor(durationMs * 1000))
            }
            return ProgressiveMediaSource.Factory(SabrDataSource.Factory(session, type, generation), extractors)
                // The session paces the download by the playhead, so the loader is never paused half way
                // through a segment to wait for the player's load control.
                .setContinueLoadingCheckIntervalBytes(Int.MAX_VALUE)
                .createMediaSource(
                    MediaItem.Builder()
                        .setUri("sabr://$videoId/${type.name.lowercase()}")
                        .setMediaMetadata(metadata)
                        .build(),
                )
        }
        return MergingMediaSource(track(TrackType.AUDIO, audio), track(TrackType.VIDEO, video))
    }
}
