package it.micheledg.materialious.player.playback

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Player
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData

/**
 * Writes what the player does in the first seconds under the `Startup` tag, so a stall shows next to the
 * stages: a segment load with its bytes and time, the video format in use, a rebuffer after the first
 * frame with the buffer it ran out of. Read it with `adb logcat -s Startup`.
 */
class StartupProbe(private val player: Player, private val trace: StartupTrace) : AnalyticsListener {
    private var ready = false

    private fun ahead() = (player.bufferedPosition - player.currentPosition).coerceAtLeast(0)

    override fun onPlaybackStateChanged(eventTime: AnalyticsListener.EventTime, state: Int) {
        val name = when (state) { Player.STATE_IDLE -> "IDLE"; Player.STATE_BUFFERING -> "BUFFERING"; Player.STATE_READY -> "READY"; else -> "ENDED" }
        if (state == Player.STATE_BUFFERING && ready) trace.note("rebuffer: BUFFERING after READY at ${player.currentPosition} ms, ${ahead()} ms ahead")
        else trace.note("state $name at ${player.currentPosition} ms, ${ahead()} ms ahead")
        if (state == Player.STATE_READY) ready = true
        if (state == Player.STATE_IDLE || state == Player.STATE_ENDED) ready = false
    }

    override fun onLoadCompleted(eventTime: AnalyticsListener.EventTime, loadEventInfo: LoadEventInfo, mediaLoadData: MediaLoadData) {
        if (mediaLoadData.dataType != C.DATA_TYPE_MEDIA && mediaLoadData.dataType != C.DATA_TYPE_MEDIA_INITIALIZATION) return
        val kind = if (mediaLoadData.trackType == C.TRACK_TYPE_AUDIO) "audio" else "video"
        val ms = loadEventInfo.loadDurationMs
        val kbit = if (ms > 0) loadEventInfo.bytesLoaded * 8 / ms else 0
        val init = if (mediaLoadData.dataType == C.DATA_TYPE_MEDIA_INITIALIZATION) " init" else ""
        trace.note("load $kind$init ${loadEventInfo.bytesLoaded / 1024} KiB in $ms ms ($kbit kbit/s), segment from ${mediaLoadData.mediaStartTimeMs} ms")
    }

    override fun onVideoInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?) {
        trace.note("video format ${format.width}x${format.height} ${format.bitrate / 1000} kbit/s at ${player.currentPosition} ms")
    }
}
