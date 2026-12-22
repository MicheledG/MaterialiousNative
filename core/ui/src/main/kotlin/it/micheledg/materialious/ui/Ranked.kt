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

/**
 * [compute] for [keys], off the screen's thread. Null only before the first answer; a change of keys keeps the last
 * answer on screen until the new one is ready.
 */
@Composable
fun <T : Any> rememberRanked(vararg keys: Any?, compute: () -> T): T? {
    val dispatcher = LocalRankingDispatcher.current ?: return remember(*keys) { compute() }
    val latest by rememberUpdatedState(compute)
    return produceState<T?>(null, dispatcher, *keys) {
        val work = latest
        value = withContext(dispatcher) { work() }
    }.value
}
