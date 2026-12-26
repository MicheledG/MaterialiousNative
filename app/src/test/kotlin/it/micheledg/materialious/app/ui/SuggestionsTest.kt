package it.micheledg.materialious.app.ui

import it.micheledg.materialious.data.VideoItem
import org.junit.Assert.assertEquals
import org.junit.Test

class SuggestionsTest {
    @Test fun `neither the video itself nor one that has not started plays on`() {
        val related = listOf(VideoItem(videoId = "a", title = "a"), VideoItem(videoId = "soon", title = "soon", isUpcoming = true), VideoItem(videoId = "b", title = "b"))
        assertEquals(listOf("b"), suggestionsAfter("a", related).map { it.videoId })
    }
}
