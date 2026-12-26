package it.micheledg.materialious.player.ui

import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/** A player with a position and a play state and nothing behind it, for driving the controls. */
class TestPlayer(
    var durationMs: Long = 600_000,
    var positionMs: Long = 0,
    var playing: Boolean = true,
    var speed: Float = 1f,
    var buffering: Boolean = false,
    var videoWidth: Int = 0,
    var videoHeight: Int = 0,
    var ended: Boolean = false,
    /** Set for a live: where its edge is in the window. */
    var liveEdgeMs: Long? = null,
) : SimpleBasePlayer(Looper.getMainLooper()) {
    val seeks = ArrayList<Long>()
    var repeat = Player.REPEAT_MODE_OFF

    /** Moves the position the way playback would, and tells the listeners. */
    fun moveTo(ms: Long) {
        positionMs = ms
        invalidateState()
    }

    private var firstFrame = false

    /** The first picture of the video reaches the surface. */
    fun renderFirstFrame() {
        firstFrame = true
        invalidateState()
    }

    override fun getState(): State {
        val commands = Player.Commands.Builder()
            .addAll(
                Player.COMMAND_PLAY_PAUSE, Player.COMMAND_PREPARE, Player.COMMAND_STOP, Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                Player.COMMAND_SEEK_BACK, Player.COMMAND_SEEK_TO_DEFAULT_POSITION, Player.COMMAND_SEEK_FORWARD, Player.COMMAND_SET_SPEED_AND_PITCH, Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                Player.COMMAND_GET_TIMELINE, Player.COMMAND_GET_METADATA, Player.COMMAND_SET_REPEAT_MODE,
            )
            .build()
        return State.Builder()
            .setAvailableCommands(commands)
            .setPlayWhenReady(playing, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackState(if (ended) Player.STATE_ENDED else if (buffering) Player.STATE_BUFFERING else Player.STATE_READY)
            .setVideoSize(androidx.media3.common.VideoSize(videoWidth, videoHeight))
            .setPlaylist(listOf(MediaItemData.Builder("video").setMediaItem(MediaItem.fromUri("test://video")).setDurationUs(durationMs * 1000).setIsSeekable(true).apply {
                liveEdgeMs?.let { setIsDynamic(true).setLiveConfiguration(MediaItem.LiveConfiguration.Builder().build()).setDefaultPositionUs(it * 1000) }
            }.build()))
            .setRepeatMode(repeat)
            .setNewlyRenderedFirstFrame(firstFrame.also { firstFrame = false })
            .setContentPositionMs(positionMs)
            .setPlaybackParameters(PlaybackParameters(speed))
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        playing = playWhenReady
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        seeks += positionMs
        this.positionMs = if (positionMs == androidx.media3.common.C.TIME_UNSET) liveEdgeMs ?: 0 else positionMs
        return Futures.immediateVoidFuture()
    }

    override fun handleSetPlaybackParameters(playbackParameters: PlaybackParameters): ListenableFuture<*> {
        speed = playbackParameters.speed
        return Futures.immediateVoidFuture()
    }

    override fun handleSetRepeatMode(repeatMode: Int): ListenableFuture<*> {
        repeat = repeatMode
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> = Futures.immediateVoidFuture()
    override fun handlePrepare(): ListenableFuture<*> = Futures.immediateVoidFuture()
}
