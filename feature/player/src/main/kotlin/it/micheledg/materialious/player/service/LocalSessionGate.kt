package it.micheledg.materialious.player.service

import java.util.concurrent.CopyOnWriteArraySet

/**
 * Whether the local media session steps aside. A Cast session has its own, and two cards for one video would fight over the
 * media controls; while the TV plays, the local one is withdrawn, and it comes back when the Cast session ends. Main thread only.
 */
object LocalSessionGate {
    private val listeners = CopyOnWriteArraySet<(Boolean) -> Unit>()

    @Volatile
    var yielded: Boolean = false
        private set

    fun yieldTo(cast: Boolean) {
        if (yielded == cast) return
        yielded = cast
        listeners.forEach { it(cast) }
    }

    internal fun listen(listener: (Boolean) -> Unit) { listeners.add(listener) }
    internal fun unlisten(listener: (Boolean) -> Unit) { listeners.remove(listener) }
}
