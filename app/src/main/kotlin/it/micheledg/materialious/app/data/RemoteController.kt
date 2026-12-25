package it.micheledg.materialious.app.data

import it.micheledg.materialious.network.BackendException
import it.micheledg.materialious.network.PairOutcome
import it.micheledg.materialious.network.RemoteClient
import it.micheledg.materialious.network.RemoteCommand
import it.micheledg.materialious.network.RemoteEvent
import it.micheledg.materialious.network.RemoteReceiver
import it.micheledg.materialious.network.RemoteState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class RemoteLink { Off, Connecting, Live, Offline }

/** What the remote screen shows: the TVs, the one controlled, and what it last reported. */
data class RemoteUi(
    val receivers: List<RemoteReceiver> = emptyList(),
    val selected: RemoteReceiver? = null,
    val link: RemoteLink = RemoteLink.Off,
    val state: RemoteState = RemoteState(),
    /** When [state] arrived, to move the position between reports. */
    val stateAt: Long = 0,
    val loaded: Boolean = false,
    /** The list of TVs could not be had (no network, signed out): shown instead of "no TV". */
    val loadFailed: Boolean = false,
    /** The last pairing attempt failed: the code was not valid, or too many were tried. */
    val pairFailed: PairFailure? = null,
    /** The last command did not reach the TV. */
    val commandFailed: Boolean = false,
)

enum class PairFailure { NotValid, Limited, Network }

/**
 * The phone as a remote: the TV in use, its state from the server's relay, and the commands. The TV is the source
 * of truth, so a command only shows once the TV reports it.
 */
class RemoteController(
    private val client: RemoteClient,
    private val coroutines: CoroutineScope,
    private val deviceName: String = "Phone",
    private val now: () -> Long = System::currentTimeMillis,
    private val backoffMs: List<Long> = listOf(1_000, 2_000, 5_000, 15_000),
) {
    private val _ui = MutableStateFlow(RemoteUi())
    val ui: StateFlow<RemoteUi> = _ui
    private var follow: Job? = null

    fun refresh() {
        // A retry clears the error at once, so the tap shows even when it fails again.
        _ui.update { if (it.loadFailed) it.copy(loadFailed = false, loaded = false) else it }
        coroutines.launch {
            val result = runCatching { withContext(Dispatchers.IO) { client.receivers() } }
            result.exceptionOrNull()?.let { android.util.Log.w("Remote", "the TV list failed", it) }
            val list = result.getOrNull()
            _ui.update { ui ->
                if (list == null) ui.copy(loaded = true, loadFailed = true) else ui.copy(receivers = list, loaded = true, loadFailed = false, selected = ui.selected?.let { s -> list.firstOrNull { it.id == s.id } ?: s })
            }
        }
    }

    fun select(receiver: RemoteReceiver) {
        follow?.cancel()
        _ui.update { it.copy(selected = receiver, link = RemoteLink.Connecting, state = RemoteState(), stateAt = 0, commandFailed = false) }
        follow = coroutines.launch { followLoop(receiver) }
    }

    fun disconnect() {
        follow?.cancel()
        _ui.update { it.copy(selected = null, link = RemoteLink.Off, state = RemoteState(), stateAt = 0, commandFailed = false) }
    }

    fun close() { follow?.cancel() }

    private suspend fun followLoop(receiver: RemoteReceiver) {
        var attempt = 0
        while (currentCoroutineContext().isActive) {
            try {
                withContext(Dispatchers.IO) {
                    client.follow(receiver.id, deviceName) { event ->
                        attempt = 0
                        when (event) {
                            is RemoteEvent.State -> _ui.update { it.copy(link = RemoteLink.Live, state = event.state, stateAt = now()) }
                            RemoteEvent.Offline -> _ui.update { it.copy(link = RemoteLink.Offline) }
                        }
                    }
                }
            } catch (e: BackendException) {
                // The TV is gone or the link was revoked: forget it.
                if (e.code == 404 || e.code == 401 || e.code == 403) { disconnect(); refresh(); return }
            } catch (_: java.io.IOException) {
            }
            _ui.update { if (it.link == RemoteLink.Off) it else it.copy(link = RemoteLink.Offline) }
            delay(backoffMs[minOf(attempt, backoffMs.lastIndex)])
            attempt++
        }
    }

    /** [onSent] runs once the server has taken the command for the TV. */
    fun send(command: RemoteCommand, onSent: () -> Unit = {}) {
        val id = _ui.value.selected?.id ?: return
        coroutines.launch {
            val sent = runCatching { withContext(Dispatchers.IO) { client.send(id, command, deviceName) } }
            _ui.update { it.copy(commandFailed = sent.getOrNull() != true) }
            // 404: the TV is gone.
            if (sent.getOrNull() == false) refresh()
            if (sent.getOrNull() == true) onSent()
        }
    }

    /** Links a TV with the code it shows; the TV then lists and is selected. */
    fun pair(code: String) {
        coroutines.launch { pairNow(code) }
    }

    /** [pair], waited for: null once linked, else what stopped it. */
    suspend fun pairNow(code: String): PairFailure? {
        val outcome = runCatching { withContext(Dispatchers.IO) { client.pair(code) } }.getOrNull()
        return when (outcome) {
            is PairOutcome.Linked -> {
                _ui.update { it.copy(pairFailed = null) }
                val list = runCatching { withContext(Dispatchers.IO) { client.receivers() } }.getOrDefault(emptyList())
                _ui.update { it.copy(receivers = list) }
                list.firstOrNull { it.id == outcome.id }?.let { select(it) }
                null
            }
            PairOutcome.NotValid -> PairFailure.NotValid.also { f -> _ui.update { it.copy(pairFailed = f) } }
            PairOutcome.Limited -> PairFailure.Limited.also { f -> _ui.update { it.copy(pairFailed = f) } }
            null -> PairFailure.Network.also { f -> _ui.update { it.copy(pairFailed = f) } }
        }
    }
}
