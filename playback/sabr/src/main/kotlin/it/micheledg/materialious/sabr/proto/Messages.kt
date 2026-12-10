package it.micheledg.materialious.sabr.proto

/*
 * The `video_streaming` messages SABR speaks, by hand, for the fields a playback client
 * writes or reads. Field numbers come from the generated encoders/decoders of LuanRT's
 * `googlevideo` 5.1.0 (MIT), checked against the recorded fixtures in src/test.
 */

// ---- shared ---------------------------------------------------------------------------

data class FormatId(val itag: Int = 0, val lastModified: Long = 0, val xtags: String? = null) {
    /** The key the TypeScript client uses to tell tracks apart: `itag:xtags`. */
    val key: String get() = "$itag:${xtags.orEmpty()}"

    fun encodeTo(w: ProtoWriter) {
        if (itag != 0) w.int(1, itag)
        if (lastModified != 0L) w.int(2, lastModified)
        if (!xtags.isNullOrEmpty()) w.string(3, xtags)
    }

    companion object {
        fun decode(data: ByteArray): FormatId {
            var itag = 0
            var lmt = 0L
            var xtags: String? = null
            for (f in readFields(data)) when (f.number) {
                1 -> itag = f.asInt()
                2 -> lmt = f.asLong()
                3 -> xtags = f.asString()
            }
            return FormatId(itag, lmt, xtags)
        }
    }
}

data class TimeRange(val startTicks: Long = 0, val durationTicks: Long = 0, val timescale: Int = 0) {
    fun encodeTo(w: ProtoWriter) {
        w.int(1, startTicks)
        w.int(2, durationTicks)
        w.int(3, timescale)
    }

    companion object {
        fun decode(data: ByteArray): TimeRange {
            var s = 0L
            var d = 0L
            var t = 0
            for (f in readFields(data)) when (f.number) {
                1 -> s = f.asLong()
                2 -> d = f.asLong()
                3 -> t = f.asInt()
            }
            return TimeRange(s, d, t)
        }
    }
}

// ---- request --------------------------------------------------------------------------

data class BufferedRange(
    val formatId: FormatId,
    val startTimeMs: Long,
    val durationMs: Long,
    val startSegmentIndex: Int,
    val endSegmentIndex: Int,
    val timeRange: TimeRange,
) {
    fun encodeTo(w: ProtoWriter) {
        w.message(1) { formatId.encodeTo(this) }
        w.int(2, startTimeMs)
        w.int(3, durationMs)
        w.int(4, startSegmentIndex)
        w.int(5, endSegmentIndex)
        w.message(6) { timeRange.encodeTo(this) }
    }
}

data class VideoFormatCapability(
    val videoCodec: Int,
    val maxHeight: Int,
    val maxWidth: Int,
    val maxFramerate: Int,
    val maxBitrateBps: Int,
    val is10BitSupported: Boolean,
    val efficient: Boolean = true,
)

data class AudioFormatCapability(val audioCodec: Int, val numChannels: Int, val spatialCapabilityBitmask: Int)

data class MediaCapabilities(
    val video: List<VideoFormatCapability>,
    val audio: List<AudioFormatCapability>,
    val hdrModeBitmask: Int = 3,
) {
    fun encodeTo(w: ProtoWriter) {
        for (v in video) w.message(1) {
            int(1, v.videoCodec)
            bool(2, v.efficient)
            int(3, v.maxHeight)
            int(4, v.maxWidth)
            int(11, v.maxFramerate)
            int(12, v.maxBitrateBps)
            bool(15, v.is10BitSupported)
        }
        for (a in audio) w.message(2) {
            int(1, a.audioCodec)
            int(2, a.numChannels)
            int(6, a.spatialCapabilityBitmask)
        }
        w.int(5, hdrModeBitmask)
    }
}

/** What the client says about its playback; the field numbers are ClientAbrState's. */
data class ClientAbrState(
    val playerTimeMs: Long,
    val elapsedWallTimeMs: Long,
    val timeSinceLastSeekMs: Long,
    val timeSinceLastActionMs: Long,
    val bandwidthEstimate: Long,
    val stickyResolution: Int?,
    val audioTrackId: String?,
    val drcEnabled: Boolean,
    val enableVoiceBoost: Boolean,
    val mediaCapabilities: MediaCapabilities?,
    val enabledTrackTypesBitfield: Int,
    val visibility: Int = 2,
) {
    /**
     * Written the way the reference client does: a field it sets is on the wire even when its value
     * is zero or false (the generated encoders test for `undefined`, not for the default).
     */
    fun encodeTo(w: ProtoWriter) {
        if (stickyResolution != null) w.int(21, stickyResolution)
        w.bool(22, false) // clientViewportIsFlexible
        w.int(23, bandwidthEstimate)
        w.int(28, playerTimeMs)
        w.int(29, timeSinceLastSeekMs)
        w.int(34, visibility)
        w.int(36, elapsedWallTimeMs)
        mediaCapabilities?.let { mc -> w.message(38) { mc.encodeTo(this) } }
        w.int(39, timeSinceLastActionMs)
        w.int(40, enabledTrackTypesBitfield)
        w.bool(46, drcEnabled)
        if (audioTrackId != null) w.string(69, audioTrackId)
        w.bool(71, true) // enableSabrHostFallback
        w.bool(76, enableVoiceBoost)
        w.bool(85, false) // supportsChangeType
    }
}

data class ClientInfo(
    val clientName: Int,
    val clientVersion: String,
    val osName: String? = null,
    val osVersion: String? = null,
    val hl: String? = null,
    val deviceMake: String? = null,
    val deviceModel: String? = null,
) {
    fun encodeTo(w: ProtoWriter) {
        if (!hl.isNullOrEmpty()) w.string(1, hl)
        if (!deviceMake.isNullOrEmpty()) w.string(12, deviceMake)
        if (!deviceModel.isNullOrEmpty()) w.string(13, deviceModel)
        w.int(16, clientName)
        w.string(17, clientVersion)
        if (!osName.isNullOrEmpty()) w.string(18, osName)
        if (!osVersion.isNullOrEmpty()) w.string(19, osVersion)
    }
}

/** A SABR context the server asked the client to send back: [type] and the opaque [value]. */
data class SabrContext(val type: Int, val value: ByteArray)

data class StreamerContext(
    val clientInfo: ClientInfo,
    val poToken: ByteArray?,
    val playbackCookie: ByteArray?,
    val sabrContexts: List<SabrContext>,
    val unsentSabrContexts: List<Int>,
) {
    fun encodeTo(w: ProtoWriter) {
        w.message(1) { clientInfo.encodeTo(this) }
        if (poToken != null && poToken.isNotEmpty()) w.bytes(2, poToken)
        if (playbackCookie != null && playbackCookie.isNotEmpty()) w.bytes(3, playbackCookie)
        for (c in sabrContexts) w.message(5) {
            int(1, c.type)
            bytes(2, c.value)
        }
        for (t in unsentSabrContexts) w.int(6, t)
    }
}

data class VideoPlaybackAbrRequest(
    val clientAbrState: ClientAbrState,
    val initializationFormatIds: List<FormatId>,
    val bufferedRanges: List<BufferedRange>,
    val videoPlaybackUstreamerConfig: ByteArray,
    val selectedAudioFormatIds: List<FormatId>,
    val selectedVideoFormatIds: List<FormatId>,
    val streamerContext: StreamerContext,
) {
    fun encode(): ByteArray {
        val w = ProtoWriter()
        w.message(1) { clientAbrState.encodeTo(this) }
        for (f in initializationFormatIds) w.message(2) { f.encodeTo(this) }
        for (b in bufferedRanges) w.message(3) { b.encodeTo(this) }
        if (videoPlaybackUstreamerConfig.isNotEmpty()) w.bytes(5, videoPlaybackUstreamerConfig)
        for (f in selectedAudioFormatIds) w.message(16) { f.encodeTo(this) }
        for (f in selectedVideoFormatIds) w.message(17) { f.encodeTo(this) }
        w.message(19) { streamerContext.encodeTo(this) }
        return w.toByteArray()
    }
}

// ---- response -------------------------------------------------------------------------

data class MediaHeader(
    val headerId: Int,
    val videoId: String,
    val itag: Int,
    val lmt: Long,
    val xtags: String?,
    val isInitializationSegment: Boolean,
    val segmentNum: Int,
    val startMs: Long,
    val durationMs: Long,
    val formatId: FormatId?,
    val segmentLengthBytes: Long,
    val timeRange: TimeRange?,
) {
    /** The track this segment belongs to, as the TypeScript client keys it. */
    val formatKey: String get() = formatId?.key ?: "$itag:${xtags.orEmpty()}"

    /** Start in ms: the header's own, or the time range converted. */
    val startTimeMs: Long
        get() {
            if (startMs > 0) return startMs
            val tr = timeRange
            return if (tr != null && tr.startTicks > 0 && tr.timescale > 0) tr.startTicks * 1000 / tr.timescale else 0
        }

    val segmentDurationMs: Long
        get() {
            if (durationMs > 0) return durationMs
            val tr = timeRange
            return if (tr != null && tr.durationTicks > 0 && tr.timescale > 0) {
                Math.ceil(tr.durationTicks * 1000.0 / tr.timescale).toLong()
            } else 0
        }

    companion object {
        fun decode(data: ByteArray): MediaHeader {
            var headerId = 0; var videoId = ""; var itag = 0; var lmt = 0L; var xtags: String? = null
            var init = false; var segNum = 0; var startMs = 0L; var durMs = 0L
            var fmt: FormatId? = null; var len = 0L; var tr: TimeRange? = null
            for (f in readFields(data)) when (f.number) {
                1 -> headerId = f.asInt()
                2 -> videoId = f.asString()
                3 -> itag = f.asInt()
                4 -> lmt = f.asLong()
                5 -> xtags = f.asString()
                8 -> init = f.asBool()
                9 -> segNum = f.asInt()
                11 -> startMs = f.asLong()
                12 -> durMs = f.asLong()
                13 -> fmt = FormatId.decode(f.asBytes())
                14 -> len = f.asLong()
                15 -> tr = TimeRange.decode(f.asBytes())
            }
            return MediaHeader(headerId, videoId, itag, lmt, xtags, init, segNum, startMs, durMs, fmt, len, tr)
        }
    }
}

data class NextRequestPolicy(
    val targetAudioReadaheadMs: Int,
    val targetVideoReadaheadMs: Int,
    val maxTimeSinceLastRequestMs: Int,
    val backoffTimeMs: Int,
    val playbackCookie: ByteArray?,
    val videoId: String?,
) {
    companion object {
        fun decode(data: ByteArray): NextRequestPolicy {
            var ta = 0; var tv = 0; var mt = 0; var bo = 0; var cookie: ByteArray? = null; var vid: String? = null
            for (f in readFields(data)) when (f.number) {
                1 -> ta = f.asInt()
                2 -> tv = f.asInt()
                3 -> mt = f.asInt()
                4 -> bo = f.asInt()
                7 -> cookie = f.asBytes()
                8 -> vid = f.asString()
            }
            return NextRequestPolicy(ta, tv, mt, bo, cookie, vid)
        }
    }
}

/** 1 attested, 2 pending (media for a limited time only), 3 rejected. */
data class StreamProtectionStatus(val status: Int, val maxRetries: Int) {
    companion object {
        fun decode(data: ByteArray): StreamProtectionStatus {
            var s = 0; var m = 0
            for (f in readFields(data)) when (f.number) {
                1 -> s = f.asInt()
                2 -> m = f.asInt()
            }
            return StreamProtectionStatus(s, m)
        }
    }
}

data class SabrRedirect(val url: String) {
    companion object {
        fun decode(data: ByteArray): SabrRedirect =
            SabrRedirect(readFields(data).firstOrNull { it.number == 1 }?.asString().orEmpty())
    }
}

data class SabrError(val type: String, val code: Int) {
    companion object {
        fun decode(data: ByteArray): SabrError {
            var t = ""; var c = 0
            for (f in readFields(data)) when (f.number) {
                1 -> t = f.asString()
                2 -> c = f.asInt()
            }
            return SabrError(t, c)
        }
    }
}

data class FormatInitializationMetadata(
    val videoId: String,
    val formatId: FormatId?,
    val endTimeMs: Long,
    val endSegmentNum: Long,
    val mimeType: String,
    val endTimeTicks: Long,
    val endTimeTimescale: Long,
) {
    companion object {
        fun decode(data: ByteArray): FormatInitializationMetadata {
            var vid = ""; var fmt: FormatId? = null; var endMs = 0L; var endSeg = 0L; var mime = ""
            var ticks = 0L; var scale = 0L
            for (f in readFields(data)) when (f.number) {
                1 -> vid = f.asString()
                2 -> fmt = FormatId.decode(f.asBytes())
                3 -> endMs = f.asLong()
                4 -> endSeg = f.asLong()
                5 -> mime = f.asString()
                9 -> ticks = f.asLong()
                10 -> scale = f.asLong()
            }
            return FormatInitializationMetadata(vid, fmt, endMs, endSeg, mime, ticks, scale)
        }
    }
}

data class SabrContextUpdate(
    val type: Int,
    val scope: Int,
    val value: ByteArray,
    val sendByDefault: Boolean,
    /** 1 overwrite, 2 keep existing. */
    val writePolicy: Int,
) {
    companion object {
        const val WRITE_KEEP_EXISTING = 2

        fun decode(data: ByteArray): SabrContextUpdate {
            var t = 0; var s = 0; var v = ByteArray(0); var d = false; var w = 0
            for (f in readFields(data)) when (f.number) {
                1 -> t = f.asInt()
                2 -> s = f.asInt()
                3 -> v = f.asBytes()
                4 -> d = f.asBool()
                5 -> w = f.asInt()
            }
            return SabrContextUpdate(t, s, v, d, w)
        }
    }
}

data class SabrContextSendingPolicy(val start: List<Int>, val stop: List<Int>, val discard: List<Int>) {
    companion object {
        /** Repeated int32 fields arrive packed (one length-delimited field) or one per tag. */
        private fun ints(f: ProtoField, into: MutableList<Int>) {
            if (f.wireType == 2) {
                val b = f.asBytes()
                var pos = 0
                while (pos < b.size) {
                    var r = 0L
                    var shift = 0
                    while (true) {
                        val x = b[pos++].toInt()
                        r = r or ((x and 0x7F).toLong() shl shift)
                        if (x and 0x80 == 0) break
                        shift += 7
                    }
                    into += r.toInt()
                }
            } else into += f.asInt()
        }

        fun decode(data: ByteArray): SabrContextSendingPolicy {
            val a = ArrayList<Int>(); val b = ArrayList<Int>(); val c = ArrayList<Int>()
            for (f in readFields(data)) when (f.number) {
                1 -> ints(f, a)
                2 -> ints(f, b)
                3 -> ints(f, c)
            }
            return SabrContextSendingPolicy(a, b, c)
        }
    }
}

data class SabrSeek(val seekMediaTime: Long, val seekMediaTimescale: Int, val seekSource: Int) {
    companion object {
        const val SOURCE_SEEK_TO_HEAD = 10

        fun decode(data: ByteArray): SabrSeek {
            var t = 0L; var s = 0; var src = 0
            for (f in readFields(data)) when (f.number) {
                1 -> t = f.asLong()
                2 -> s = f.asInt()
                3 -> src = f.asInt()
            }
            return SabrSeek(t, s, src)
        }
    }
}

/** What a RELOAD_PLAYER_RESPONSE part asks the client to send back in a new player request. */
data class ReloadPlaybackContext(val token: String?) {
    companion object {
        fun decode(data: ByteArray): ReloadPlaybackContext {
            val params = readFields(data).firstOrNull { it.number == 1 } ?: return ReloadPlaybackContext(null)
            val token = readFields(params.asBytes()).firstOrNull { it.number == 1 }?.asString()
            return ReloadPlaybackContext(token)
        }
    }
}

/** UMP part ids (video_streaming/ump_part_id). */
object UmpPartId {
    const val MEDIA_HEADER = 20
    const val MEDIA = 21
    const val MEDIA_END = 22
    const val LIVE_METADATA = 31
    const val NEXT_REQUEST_POLICY = 35
    const val FORMAT_INITIALIZATION_METADATA = 42
    const val SABR_REDIRECT = 43
    const val SABR_ERROR = 44
    const val SABR_SEEK = 45
    const val RELOAD_PLAYER_RESPONSE = 46
    const val SABR_CONTEXT_UPDATE = 57
    const val STREAM_PROTECTION_STATUS = 58
    const val SABR_CONTEXT_SENDING_POLICY = 59
}
