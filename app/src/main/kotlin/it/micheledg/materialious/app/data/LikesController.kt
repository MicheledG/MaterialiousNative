package it.micheledg.materialious.app.data

import it.micheledg.materialious.data.PlaylistRepository
import it.micheledg.materialious.data.VideoRef
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The liked videos as every Like button shows them. Likes live in a private playlist: a tap shows at once and is undone if
 * the server refuses it, and the list is read again whenever a playlist changes, whoever changed it.
 */
class LikesController(
    private val scope: CoroutineScope,
    private val playlists: PlaylistRepository,
    private val onLiked: (VideoRef) -> Unit = {},
    private val onFailed: () -> Unit = {},
) {
    private val _ids = MutableStateFlow(emptySet<String>())
    val ids: StateFlow<Set<String>> = _ids.asStateFlow()

    /** Taps the server has not answered yet: what it lists meanwhile is older than what is shown. */
    private val writing = MutableStateFlow(0)

    /** Keeps [ids] in step with the server for as long as it runs. */
    suspend fun follow() = playlists.changes.collectLatest {
        var wait = FIRST_RETRY_MS
        while (true) {
            writing.first { it == 0 }
            val read = runCatching { playlists.likedIds() }.getOrNull()
            if (read == null) {
                delay(wait)
                wait = minOf(wait * 2, LAST_RETRY_MS)
            } else if (writing.value == 0) {
                _ids.value = read
                break
            }
        }
    }

    fun toggle(video: VideoRef) {
        val on = video.videoId !in _ids.value
        show(video.videoId, on)
        if (on) onLiked(video)
        writing.update { it + 1 }
        scope.launch {
            try {
                if (!runCatching { playlists.setLiked(video, on) }.getOrDefault(false)) {
                    show(video.videoId, !on)
                    onFailed()
                }
            } finally {
                writing.update { it - 1 }
            }
        }
    }

    private fun show(videoId: String, on: Boolean) = _ids.update { if (on) it + videoId else it - videoId }

    private companion object {
        const val FIRST_RETRY_MS = 5_000L
        const val LAST_RETRY_MS = 5 * 60_000L
    }
}
