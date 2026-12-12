package it.micheledg.materialious.app.data

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import android.os.Looper
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.junit.Assert.assertEquals
import org.junit.Test

/** A player holding a list of items, with the answers the remote's mapping reads. */
private class ListPlayer(
    private val items: List<MediaItem>,
    private val index: Int = 0,
    private val state: Int = Player.STATE_READY,
    private val playing: Boolean = true,
    private val live: Boolean = false,
) : SimpleBasePlayer(Looper.getMainLooper()) {
    override fun getState(): State = State.Builder()
        .setAvailableCommands(Player.Commands.EMPTY)
        .setPlaylist(items.map { SimpleBasePlayer.MediaItemData.Builder(it.mediaId).setMediaItem(it).setDurationUs(120_000_000L).setIsDynamic(live).setLiveConfiguration(if (live) MediaItem.LiveConfiguration.UNSET else null).build() })
        .setCurrentMediaItemIndex(index)
        .setContentPositionMs(30_500)
        .setPlaybackState(state)
        .setPlayWhenReady(playing, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        .setPlaybackParameters(PlaybackParameters(1.5f))
        .build()
}

@RunWith(RobolectricTestRunner::class)
class CastRemoteStateTest {
    private fun item(id: String, title: String) =
        MediaItem.Builder().setMediaId(id).setUri("https://tv.example/m/$id").setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist("Author").build()).build()

    @Test fun anEmptyPlayerIsIdle() {
        assertEquals("idle", remoteStateOf(ListPlayer(emptyList(), state = Player.STATE_IDLE), 1.0, false).status)
    }

    @Test fun theCurrentItemTheQueueAfterItAndTheClock() {
        val player = ListPlayer(listOf(item("aaaaaaaaaaa", "One"), item("bbbbbbbbbbb", "Two"), item("ccccccccccc", "Three")))
        val state = remoteStateOf(player, 0.4, true)
        assertEquals("aaaaaaaaaaa", state.videoId)
        assertEquals("One", state.title)
        assertEquals("Author", state.author)
        assertEquals("playing", state.status)
        assertEquals(listOf("bbbbbbbbbbb", "ccccccccccc"), state.queue.map { it.videoId })
        assertEquals("Two", state.queue.first().title)
        assertEquals(0.4, state.volume, 0.0)
        assertEquals(true, state.muted)
        assertEquals(1.5, state.speed, 0.0)
        assertEquals(30.5, state.position, 0.0)
        assertEquals(120.0, state.duration, 0.0)
    }

    @Test fun statusFollowsThePlayerState() {
        val one = listOf(item("aaaaaaaaaaa", "One"))
        assertEquals("paused", remoteStateOf(ListPlayer(one, playing = false), 1.0, false).status)
        assertEquals("buffering", remoteStateOf(ListPlayer(one, state = Player.STATE_BUFFERING), 1.0, false).status)
        assertEquals("ended", remoteStateOf(ListPlayer(one, state = Player.STATE_ENDED), 1.0, false).status)
        assertEquals("loading", remoteStateOf(ListPlayer(one, state = Player.STATE_IDLE), 1.0, false).status)
        assertEquals(true, remoteStateOf(ListPlayer(one, live = true), 1.0, false).live)
    }
}
