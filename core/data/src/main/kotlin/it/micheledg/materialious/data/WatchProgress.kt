package it.micheledg.materialious.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * How much of each video the viewer already watched, for the red bar along the foot of a thumbnail wherever a card
 * is shown (YouTube draws it on every list, not only in History). Cards ask with [want]; the asks of one frame are
 * merged into batched history look-ups. A video the history does not know has no entry, so no bar.
 */
class WatchProgress(
    private val history: HistoryRepository,
    private val scope: CoroutineScope,
    private val ttlMillis: Long = 120_000,
    private val clock: () -> Long = System::currentTimeMillis,
    private val batchSize: Int = 30,
    private val gatherMillis: Long = 60,
) {
    private val _fractions = MutableStateFlow<Map<String, Float>>(emptyMap())

    /** Video id to 0..1 watched; read it in composition, it changes as look-ups land. */
    val fractions: StateFlow<Map<String, Float>> = _fractions.asStateFlow()

    /** False when the profile keeps no history: nothing is ever known, and chips that read it have nothing to offer. */
    val available: Boolean get() = history.available

    private val lock = Any()
    private val askedAt = HashMap<String, Long>()
    private val pending = LinkedHashSet<String>()
    private var draining = false

    /** Asks for [videoId]; a recent answer is not asked again. */
    fun want(videoId: String) {
        if (!history.available || videoId.isEmpty()) return
        val start = synchronized(lock) {
            val at = askedAt[videoId]
            if (at != null && clock() - at < ttlMillis) return
            pending += videoId
            (!draining).also { if (it) draining = true }
        }
        if (start) scope.launch {
            delay(gatherMillis)
            drain()
        }
    }

    /** Looks up everything asked so far, a batch at a time. */
    internal suspend fun drain() {
        while (true) {
            val batch = synchronized(lock) {
                val b = pending.take(batchSize)
                pending.removeAll(b.toSet())
                if (b.isEmpty()) draining = false
                b
            }
            if (batch.isEmpty()) return
            load(batch)
        }
    }

    internal suspend fun load(ids: List<String>) {
        val found = runCatching { history.of(ids) }.getOrNull()
        val now = clock()
        synchronized(lock) {
            // A failed look-up is tried again at the next ask, not after the time to live.
            if (found != null) ids.forEach { askedAt[it] = now }
        }
        if (found == null) return
        val byId = found.associateBy { it.videoId }
        _fractions.value = _fractions.value.toMutableMap().also { map ->
            ids.forEach { id ->
                val f = byId[id]?.let { fraction(it.progress, it.lengthSeconds) } ?: 0f
                if (f > 0f) map[id] = f else map.remove(id)
            }
        }
    }

    /** The viewer just played [videoId]: the bar follows without another look-up. */
    fun record(videoId: String, progressSeconds: Int, lengthSeconds: Int) {
        val f = fraction(progressSeconds, lengthSeconds)
        synchronized(lock) { askedAt[videoId] = clock() }
        _fractions.value = _fractions.value.toMutableMap().also { if (f > 0f) it[videoId] = f else it.remove(videoId) }
    }

    /** Forgets everything (the history was cleared or the profile changed). */
    fun reset() {
        synchronized(lock) { askedAt.clear(); pending.clear() }
        _fractions.value = emptyMap()
    }

    companion object {
        fun fraction(progressSeconds: Int, lengthSeconds: Int): Float =
            if (lengthSeconds > 0 && progressSeconds > 0) (progressSeconds.toFloat() / lengthSeconds).coerceIn(0f, 1f) else 0f
    }
}
