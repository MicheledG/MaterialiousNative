package it.micheledg.materialious.player.playback

import it.micheledg.materialious.network.PlainAnswer
import it.micheledg.materialious.network.PlainFormat

/**
 * A DASH manifest for the files of a plain player answer. Every stream is one file addressed by
 * its byte ranges (`SegmentBase`), so Media3 reads the index with a range request and then fetches
 * the segments it needs; each address goes through the backend's `/api/proxy` because a signed
 * googlevideo address only works from the backend's own.
 */
class PlainStreams(
    val client: String,
    val mpd: String,
    /** Heights on offer, tallest first. */
    val heights: List<Int>,
    /** Language of the audio track played (`it`), from its id (`it.4`, `en-US.4`); null when the file names none. */
    val audioLanguage: String?,
    val durationMs: Long,
) {
    companion object {
        /**
         * One H.264 representation per height (the best bitrate of each) up to [maxHeight], and the
         * default AAC audio track. Null when the answer has no such pair: the video then plays over SABR.
         */
        fun build(answer: PlainAnswer.Plain, proxy: (String) -> String, maxHeight: Int): PlainStreams? {
            val files = answer.formats.filter { !it.muxed }
            val videos = files.filter { it.isVideo && it.mimeType.contains("mp4") && it.codec.startsWith("avc1") }
                .groupBy { it.height }
                .mapValues { (_, group) -> group.maxBy { it.bitrate } }
                .filterKeys { it in 1..maxHeight }
                .values.sortedByDescending { it.height }
            val aac = files.filter { it.isAudio && it.mimeType.contains("mp4") && it.codec.startsWith("mp4a") }
            // The track the video was made in. "Default" is the viewer's language, which on a dubbed video is the dub.
            val audio = (aac.filter { it.audioTrackName?.contains("original", ignoreCase = true) == true }.ifEmpty { aac.filter { it.audioIsDefault } })
                .maxByOrNull { it.bitrate } ?: return null
            if (videos.isEmpty()) return null
            val durationMs = if (answer.lengthSeconds > 0) answer.lengthSeconds * 1000 else audio.approxDurationMs
            val builder = StringBuilder()
            builder.append("""<?xml version="1.0" encoding="UTF-8"?>""")
            builder.append("""<MPD xmlns="urn:mpeg:dash:schema:mpd:2011" type="static" profiles="urn:mpeg:dash:profile:isoff-on-demand:2011" """)
            builder.append("""minBufferTime="PT2S" mediaPresentationDuration="PT${durationMs / 1000.0}S"><Period>""")
            builder.append("""<AdaptationSet id="0" contentType="video" mimeType="video/mp4" segmentAlignment="true" subsegmentAlignment="true" startWithSAP="1">""")
            for (v in videos) representation(builder, v, proxy, "frameRate=\"${v.fps.coerceAtLeast(1)}\" width=\"${v.width}\" height=\"${v.height}\"")
            builder.append("</AdaptationSet>")
            builder.append("""<AdaptationSet id="1" contentType="audio" mimeType="audio/mp4" segmentAlignment="true" subsegmentAlignment="true" startWithSAP="1"""")
            audio.audioTrackId?.substringBefore('.')?.substringBefore('-')?.takeIf { it.length in 2..3 }?.let { builder.append(" lang=\"$it\"") }
            builder.append(">")
            representation(builder, audio, proxy, "audioSamplingRate=\"44100\"")
            builder.append("</AdaptationSet></Period></MPD>")
            return PlainStreams(answer.client, builder.toString(), videos.map { it.height }, audio.audioTrackId?.substringBefore('.')?.substringBefore('-'), durationMs)
        }

        private fun representation(out: StringBuilder, f: PlainFormat, proxy: (String) -> String, extra: String) {
            out.append("""<Representation id="${f.itag}" codecs="${f.codec}" bandwidth="${f.bitrate}" $extra>""")
            out.append("<BaseURL>").append(escape(proxy(f.url))).append("</BaseURL>")
            out.append("""<SegmentBase indexRange="${f.index}"><Initialization range="${f.init}"/></SegmentBase>""")
            out.append("</Representation>")
        }

        private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    }
}
