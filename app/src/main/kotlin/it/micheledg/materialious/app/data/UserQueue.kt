package it.micheledg.materialious.app.data

import it.micheledg.materialious.data.VideoRef
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** One video waiting in the queue the viewer builds by hand. */
@Serializable
data class QueuedVideo(val videoId: String, val title: String = "", val author: String = "", val authorId: String = "") {
    companion object {
        fun of(ref: VideoRef) = QueuedVideo(ref.videoId, ref.title, ref.author, ref.authorId)
    }
}

/**
 * The queue of "Play next" and "Add to queue": independent of any playlist, kept for this profile on the device (it
 * survives the app being killed). What is in it plays before the rest of a playlist and before autoplay's suggestion.
 */
class UserQueue(private val scope: CoroutineScope, private val prefs: LocalPrefs) {
    private val writes = kotlinx.coroutines.sync.Mutex()
    private val _items = MutableStateFlow<List<QueuedVideo>>(emptyList())
    val items: StateFlow<List<QueuedVideo>> = _items.asStateFlow()

    init {
        scope.launch {
            val stored = prefs.userQueue.first()?.let { runCatching { json.decodeFromString(ListSerializer(QueuedVideo.serializer()), it) }.getOrNull() }.orEmpty()
            // Something queued before the stored list was read goes after it.
            _items.update { now -> (stored + now).distinctBy { it.videoId }.take(MAX) }
            save()
        }
    }

    /** Puts [video] first; a copy further down moves up. */
    fun playNext(video: QueuedVideo) = change { listOf(video) + it.filterNot { q -> q.videoId == video.videoId } }

    /** Puts [video] last; one already queued keeps its place. */
    fun add(video: QueuedVideo) = change { if (it.any { q -> q.videoId == video.videoId }) it else (it + video).takeLast(MAX) }

    fun remove(index: Int) = change { it.filterIndexed { i, _ -> i != index } }

    fun moveUp(index: Int) = change { list ->
        if (index !in 1 until list.size) list else list.toMutableList().also { java.util.Collections.swap(it, index, index - 1) }
    }

    /** Takes [videoId] out when it is opened on its own: what is playing is not waiting. */
    fun drop(videoId: String) { if (_items.value.any { it.videoId == videoId }) change { it.filterNot { q -> q.videoId == videoId } } }

    fun clear() = change { emptyList() }

    /** Drops the first [count] videos (they are being played) and returns the one at the end of them; null when there is none. */
    fun takeThrough(index: Int): QueuedVideo? {
        val now = _items.value
        val picked = now.getOrNull(index) ?: return null
        change { it.drop(index + 1) }
        return picked
    }

    /** The first queued video, taken off; null when the queue is empty. */
    fun pop(): QueuedVideo? = takeThrough(0)

    private fun change(edit: (List<QueuedVideo>) -> List<QueuedVideo>) {
        _items.update(edit)
        save()
    }

    private fun save() {
        // Each write takes the queue as it is when it runs, so whichever runs last stores the latest state.
        scope.launch {
            writes.withLock {
                val now = _items.value
                prefs.writeUserQueue(if (now.isEmpty()) null else json.encodeToString(ListSerializer(QueuedVideo.serializer()), now))
            }
        }
    }

    companion object {
        const val MAX = 200
        private val json = Json { ignoreUnknownKeys = true }
    }
}
