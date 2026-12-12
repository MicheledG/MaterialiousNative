package it.micheledg.materialious.app.data

import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** A player with one video, standing in for the CastPlayer of a session. */
private class OneVideo : SimpleBasePlayer(Looper.getMainLooper()) {
    override fun getState(): State = State.Builder()
        .setAvailableCommands(Player.Commands.Builder().addAll(Player.COMMAND_PLAY_PAUSE, Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, Player.COMMAND_GET_CURRENT_MEDIA_ITEM).build())
        .setPlaylist(listOf(SimpleBasePlayer.MediaItemData.Builder("v1").setMediaItem(MediaItem.Builder().setMediaId("v1").setMediaMetadata(MediaMetadata.Builder().setTitle("A video").build()).build()).setDurationUs(60_000_000L).build()))
        .setPlaybackState(Player.STATE_READY)
        .setPlayWhenReady(true, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        .build()
}

@RunWith(RobolectricTestRunner::class)
class CastSessionServiceTest {
    private val built = mutableListOf<org.robolectric.android.controller.ServiceController<CastSessionService>>()

    @After fun reset() {
        built.forEach { it.destroy() }
        CastSessionHost.set(null)
    }

    private fun service() = Robolectric.buildService(CastSessionService::class.java).also { built += it }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Test fun aCastSessionGetsAMediaSessionBoundToItsPlayer() {
        val player = OneVideo()
        CastSessionHost.set(player)
        val controller = service().create()
        idle()
        val sessions = controller.get().sessions
        assertEquals(1, sessions.size)
        assertEquals("cast", sessions.single().id)
        assertTrue(sessions.single().player === player)
    }

    @Test fun theSessionFollowsTheServiceWhileItRuns() {
        val controller = service().create()
        idle()
        assertTrue(controller.get().sessions.isEmpty() || CastSessionHost.player == null)
        CastSessionHost.set(OneVideo())
        idle()
        assertEquals(1, controller.get().sessions.size)
    }

    @Test fun endingTheCastSessionRemovesTheSessionAndStopsTheService() {
        val controller = service().create()
        CastSessionHost.set(OneVideo())
        idle()
        CastSessionHost.set(null)
        idle()
        assertTrue(controller.get().sessions.isEmpty())
        assertTrue(shadowOf(controller.get()).isStoppedBySelf)
    }
}
