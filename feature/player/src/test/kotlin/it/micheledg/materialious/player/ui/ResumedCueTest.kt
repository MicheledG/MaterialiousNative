package it.micheledg.materialious.player.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h800dp-xxhdpi")
class ResumedCueTest {
    @get:Rule val rule = createComposeRule()

    private fun show(videoId: String, at: Long) {
        val state = SnackbarHostState()
        rule.setContent { MaterialTheme { ResumedCue(state, videoId, at); SnackbarHost(state) } }
    }

    @Test fun `a video that resumed from the history says where`() {
        show("v", 201_000)
        rule.onNodeWithText("Resumed at 3:21").assertExists()
    }

    @Test fun `an hour in reads with hours`() {
        show("v", 3_725_000)
        rule.onNodeWithText("Resumed at 1:02:05").assertExists()
    }

    @Test fun `a start from the beginning says nothing`() {
        show("v", 0)
        rule.onNodeWithText("Resumed at 0:00").assertDoesNotExist()
    }

    @Test fun `the next video that resumes gets its own cue`() {
        val video = mutableStateOf("a")
        val at = mutableStateOf(60_000L)
        val state = SnackbarHostState()
        rule.setContent { MaterialTheme { ResumedCue(state, video.value, at.value); SnackbarHost(state) } }
        rule.onNodeWithText("Resumed at 1:00").assertExists()
        video.value = "b"; at.value = 125_000
        rule.waitForIdle()
        rule.onNodeWithText("Resumed at 2:05").assertExists()
    }
}
