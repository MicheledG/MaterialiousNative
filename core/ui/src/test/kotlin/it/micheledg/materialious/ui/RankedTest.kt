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

    @Test fun `repeated ids still make distinct keys`() {
        assertEquals(listOf("a", "b", "a#2"), uniqueKeys(listOf("a", "b", "a")))
    }
}
