package it.micheledg.materialious.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/** Where lists are ranked. The app provides a background dispatcher; null (tests, previews) computes in place. */
val LocalRankingDispatcher = staticCompositionLocalOf<CoroutineDispatcher?> { null }

/** Holds the last answer of [rememberRanked] and what it was for, above the screen that shows it. */
class RankedSlot<T : Any> {
    internal var keys: List<Any?>? = null
    internal var value: T? = null
}

/**
 * [compute] for [keys], off the screen's thread. Null only before the first answer; a change of keys keeps the last
 * answer on screen until the new one is ready. With a [slot] a screen that comes back starts from the answer it left,
 * and computes again only when the keys have changed.
 */
@Composable
fun <T : Any> rememberRanked(vararg keys: Any?, slot: RankedSlot<T>? = null, compute: () -> T): T? {
    val dispatcher = LocalRankingDispatcher.current ?: return remember(*keys) { compute() }
    val latest by rememberUpdatedState(compute)
    return produceState<T?>(slot?.value, dispatcher, *keys) {
        val now = keys.toList()
        if (slot?.value != null && slot.keys == now) { value = slot.value; return@produceState }
        val work = latest
        val answer = withContext(dispatcher) { work() }
        slot?.let { it.keys = now; it.value = answer }
        value = answer
    }.value
}
