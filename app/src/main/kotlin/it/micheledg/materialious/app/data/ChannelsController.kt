package it.micheledg.materialious.app.data

import it.micheledg.materialious.data.Subscription
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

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
    /** The list as last read, to show at once while it is read again. */
    known: List<Subscription>? = null,
) {
    private val _state = MutableStateFlow(ChannelsState(channels = known))
    val state: StateFlow<ChannelsState> = _state.asStateFlow()

    /** Changes made here that the server has not answered yet, and all those made: a list read across one is older than what is shown. */
    private val writing = MutableStateFlow(0)
    private val made = AtomicInteger()
    private var reading = false
    private var again = false

    /** Reads the list; a [quiet] read, after a change made elsewhere, shows neither its progress nor its failure. */
    fun refresh(quiet: Boolean = false) {
        if (!quiet) _state.update { it.copy(refreshing = true, failed = false) }
        again = true
        if (reading) return
        reading = true
        scope.launch {
            try {
                while (again) {
                    again = false
                    writing.first { it == 0 }
                    val before = made.get()
                    val channels = list()
                    if (made.get() == before) _state.update { it.copy(channels = channels, failed = false) } else again = true
                }
                _state.update { it.copy(refreshing = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { if (it.refreshing || it.channels == null) it.copy(channels = it.channels ?: emptyList(), refreshing = false, failed = true) else it }
            } finally {
                reading = false
            }
        }
    }

    fun remove(channel: Subscription) {
        drop(channel)
        write({ unsubscribe(channel.authorId) }, undo = { put(channel) })
    }

    fun restore(channel: Subscription) {
        put(channel)
        write({ subscribe(channel.authorId, channel.author) }, undo = { drop(channel) })
    }

    private fun write(change: suspend () -> Unit, undo: () -> Unit) {
        made.incrementAndGet()
        writing.update { it + 1 }
        writes.launch {
            try {
                change()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                undo()
                onFailed()
            } finally {
                writing.update { it - 1 }
            }
        }
    }

    private fun drop(channel: Subscription) = _state.update { s -> s.copy(channels = s.channels?.filterNot { it.authorId == channel.authorId }) }

    private fun put(channel: Subscription) = _state.update { s ->
        val now = s.channels.orEmpty()
        if (now.any { it.authorId == channel.authorId }) s else s.copy(channels = now + channel)
    }
}
