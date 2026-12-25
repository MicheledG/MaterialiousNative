package it.micheledg.materialious.player

import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import java.util.concurrent.CopyOnWriteArrayList

/** What the previous and next buttons outside the app open: the neighbours in the queue, or what autoplay would open next. */
class MediaSkips(val previous: () -> Unit, val next: () -> Unit)

/**
 * The one-video player of the app, with previous and next on it: the notification, lock screen and headset buttons come
 * from the commands a session's player offers, and a single video has no neighbours of its own. Past the first seconds,
 * previous restarts the video, as in the YouTube app.
 */
internal class SessionPlayer(
    player: Player,
    /** The chapter playing now, when the video has chapters: the notification and lock screen show it as the title. */
    private val chapter: () -> String? = { null },
    /** The player still holds the video being replaced: its position means nothing and it takes no seek. */
    private val replacing: () -> Boolean = { false },
    /** Play or pause asked for through the session (notification, lock screen, headset), before the player hears it. */
    private val onPlayPause: (play: Boolean) -> Unit = {},
    private val skips: () -> MediaSkips?,
) : ForwardingPlayer(player) {
    private val listeners = CopyOnWriteArrayList<Player.Listener>()

    override fun addListener(listener: Player.Listener) { listeners += listener; super.addListener(listener) }
    override fun removeListener(listener: Player.Listener) { listeners -= listener; super.removeListener(listener) }

    /**
     * The video's metadata with the chapter as the title, the video's title and channel under it. Only the session sees
     * this: the media item is not touched, so the source is not rebuilt at a chapter change.
     */
    override fun getMediaMetadata(): MediaMetadata {
        val base = super.getMediaMetadata()
        val title = chapter() ?: return base
        return base.buildUpon().setTitle(title)
            .setArtist(listOfNotNull(base.title, base.artist).joinToString(" \u00b7 ").ifEmpty { null })
            .build()
    }

    /** The chapter changed: tells the session its metadata did. */
    fun chapterChanged() { val m = mediaMetadata; listeners.forEach { it.onMediaMetadataChanged(m) } }

    override fun getAvailableCommands(): Player.Commands = super.getAvailableCommands().buildUpon()
        .addAll(
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
        ).build()

    override fun isCommandAvailable(command: Int): Boolean = availableCommands.contains(command)
    override fun hasNextMediaItem(): Boolean = true
    override fun hasPreviousMediaItem(): Boolean = true

    override fun seekToNext() { skips()?.next?.invoke() }
    override fun seekToNextMediaItem() = seekToNext()

    override fun seekToPrevious() {
        val handler = skips()
        if (handler == null || (!replacing() && currentPosition > RESTART_AFTER_MS)) seekTo(0) else handler.previous()
    }
    override fun seekToPreviousMediaItem() = seekToPrevious()

    override fun play() { onPlayPause(true); super.play() }
    override fun pause() { onPlayPause(false); super.pause() }
    override fun setPlayWhenReady(playWhenReady: Boolean) { onPlayPause(playWhenReady); super.setPlayWhenReady(playWhenReady) }

    override fun seekTo(positionMs: Long) { if (!replacing()) super.seekTo(positionMs) }
    override fun seekTo(mediaItemIndex: Int, positionMs: Long) { if (!replacing()) super.seekTo(mediaItemIndex, positionMs) }
    override fun seekBack() { if (!replacing()) super.seekBack() }
    override fun seekForward() { if (!replacing()) super.seekForward() }
    override fun seekToDefaultPosition() { if (!replacing()) super.seekToDefaultPosition() }
    override fun seekToDefaultPosition(mediaItemIndex: Int) { if (!replacing()) super.seekToDefaultPosition(mediaItemIndex) }

    private companion object { const val RESTART_AFTER_MS = 3_000L }
}
