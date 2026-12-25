package it.micheledg.materialious.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import kotlinx.coroutines.asCoroutineDispatcher
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.Executors
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RankedTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `ranking runs on the dispatcher the app provides`() {
        val executor = Executors.newSingleThreadExecutor { Thread(it, "ranking") }
        var seen: String? = null
        compose.setContent {
            CompositionLocalProvider(LocalRankingDispatcher provides executor.asCoroutineDispatcher()) {
                seen = rememberRanked("key") { Thread.currentThread().name }
            }
        }
        compose.waitUntil(5_000) { seen != null }
        assertEquals(true, seen!!.startsWith("ranking"))
        executor.shutdown()
    }

    @Test fun `a screen that comes back starts from the list it left`() {
        val slot = RankedSlot<String>()
        var runs = 0
        val shown = ArrayList<String?>()
        var visible by androidx.compose.runtime.mutableStateOf(true)
        var key by androidx.compose.runtime.mutableStateOf("a")
        val executor = Executors.newSingleThreadExecutor()
        val dispatcher = executor.asCoroutineDispatcher()
        compose.setContent {
            CompositionLocalProvider(LocalRankingDispatcher provides dispatcher) {
                if (visible) shown += rememberRanked(key, slot = slot) { runs++; "list $key" }
            }
        }
        compose.waitUntil(5_000) { shown.lastOrNull() == "list a" }
        compose.runOnIdle { visible = false }
        compose.waitForIdle()
        shown.clear()
        compose.runOnIdle { visible = true }
        compose.waitForIdle()
        assertEquals("list a", shown.first())
        assertEquals(1, runs)
        compose.runOnIdle { key = "b" }
        compose.waitForIdle()
        compose.waitUntil(5_000) { shown.last() == "list b" }
        assertEquals(false, null in shown)
        executor.shutdown()
    }

    @Test fun `repeated ids still make distinct keys`() {
        assertEquals(listOf("a", "b", "a#2"), uniqueKeys(listOf("a", "b", "a")))
    }
}
