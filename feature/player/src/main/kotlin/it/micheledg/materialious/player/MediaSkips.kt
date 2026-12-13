package it.micheledg.materialious.player

import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player

/** What the previous and next buttons outside the app open: the neighbours in the queue, or what autoplay would open next. */
class MediaSkips(val previous: () -> Unit, val next: () -> Unit)

/**
 * The one-video player of the app, with previous and next on it: the notification, lock screen and headset buttons come
 * from the commands a session's player offers, and a single video has no neighbours of its own. Past the first seconds,
 * previous restarts the video, as in the YouTube app.
 */
internal class SessionPlayer(player: Player, private val skips: () -> MediaSkips?) : ForwardingPlayer(player) {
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
        if (handler == null || currentPosition > RESTART_AFTER_MS) seekTo(0) else handler.previous()
    }
    override fun seekToPreviousMediaItem() = seekToPrevious()

    private companion object { const val RESTART_AFTER_MS = 3_000L }
}
