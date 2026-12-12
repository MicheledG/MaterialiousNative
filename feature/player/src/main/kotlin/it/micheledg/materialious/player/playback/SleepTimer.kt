package it.micheledg.materialious.player.playback

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What the sleep timer is set to. */
sealed interface Sleep {
    data object Off : Sleep

    /** Pause after [minutes], counted from when it was set. */
    data class After(val minutes: Int) : Sleep

    /** Pause when the video being watched ends, and do not play on to the next one. */
    data object EndOfVideo : Sleep

    companion object {
        /** The choices offered, in the order of the list. */
        val choices: List<Sleep> = listOf(Off, After(5), After(10), After(15), After(30), After(45), After(60), EndOfVideo)
    }
}

/**
 * The sleep timer of the YouTube app: after a set time, or at the end of the video, playback pauses by itself.
 * It keeps no clock of its own beyond the coroutine delay, so a test drives it with virtual time.
 */
class SleepTimer(private val scope: CoroutineScope, private val onFire: () -> Unit) {
    private val _state = MutableStateFlow<Sleep>(Sleep.Off)
    val state: StateFlow<Sleep> = _state.asStateFlow()
    private var job: Job? = null

    fun set(choice: Sleep) {
        job?.cancel()
        job = null
        _state.value = choice
        if (choice is Sleep.After) {
            job = scope.launch {
                delay(choice.minutes * 60_000L)
                _state.value = Sleep.Off
                onFire()
            }
        }
    }

    /** The video ended. True when this timer was waiting for that: it fires, and the caller must not play on. */
    fun videoEnded(): Boolean {
        if (_state.value != Sleep.EndOfVideo) return false
        _state.value = Sleep.Off
        onFire()
        return true
    }
}
