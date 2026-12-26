package it.micheledg.materialious.app.data

import it.micheledg.materialious.data.Subscription
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ChannelsState(
    /** Null until the first answer. */
    val channels: List<Subscription>? = null,
    val refreshing: Boolean = false,
    val failed: Boolean = false,
)

/**
 * The channels the profile follows, with unsubscribe and re-subscribe. A change shows at once and is undone on
 * screen if the server refuses it, so a tap never waits for the network.
 */
class ChannelsController(
    private val scope: CoroutineScope,
    private val list: suspend () -> List<Subscription>,
    private val subscribe: suspend (channelId: String, name: String) -> Unit,
    private val unsubscribe: suspend (channelId: String) -> Unit,
    /** Where the changes run: one that outlives the screen finishes them after it is left. */
    private val writes: CoroutineScope = scope,
    /** The server did not take a change, and the list is back to what it was. */
    private val onFailed: () -> Unit = {},
) {
    private val _state = MutableStateFlow(ChannelsState())
    val state: StateFlow<ChannelsState> = _state.asStateFlow()

    fun refresh() {
        if (_state.value.refreshing) return
        _state.update { it.copy(refreshing = true, failed = false) }
        scope.launch {
            try {
                val channels = list()
                _state.update { it.copy(channels = channels, refreshing = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(channels = it.channels ?: emptyList(), refreshing = false, failed = true) }
            }
        }
    }

    fun remove(channel: Subscription) {
        drop(channel)
        writes.launch { runCatchingKeep { unsubscribe(channel.authorId) }.onFailure { put(channel); onFailed() } }
    }

    fun restore(channel: Subscription) {
        put(channel)
        writes.launch { runCatchingKeep { subscribe(channel.authorId, channel.author) }.onFailure { drop(channel); onFailed() } }
    }

    private fun drop(channel: Subscription) = _state.update { s -> s.copy(channels = s.channels?.filterNot { it.authorId == channel.authorId }) }

    private fun put(channel: Subscription) = _state.update { s ->
        val now = s.channels.orEmpty()
        if (now.any { it.authorId == channel.authorId }) s else s.copy(channels = now + channel)
    }

    private inline fun runCatchingKeep(block: () -> Unit): Result<Unit> =
        try { Result.success(block()) } catch (e: CancellationException) { throw e } catch (e: Exception) { Result.failure(e) }
}
