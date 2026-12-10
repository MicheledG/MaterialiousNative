package it.micheledg.materialious.app

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import it.micheledg.materialious.BuildConfig
import it.micheledg.materialious.app.playback.LoadedVideo
import it.micheledg.materialious.app.playback.SabrMediaSource
import it.micheledg.materialious.app.playback.ReplayedPlayer
import it.micheledg.materialious.app.playback.VideoLoader
import it.micheledg.materialious.network.BackendClient
import it.micheledg.materialious.sabr.SabrFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "SabrPlayer"

data class UiState(
    val backendUrl: String = "",
    val username: String = "",
    val signedIn: Boolean = false,
    val busy: Boolean = false,
    val videoId: String = "",
    val title: String? = null,
    val heights: List<Int> = emptyList(),
    val height: Int? = null,
    val message: String? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0,
    val bufferedMs: Long = 0,
    val durationMs: Long = 0,
    val playerState: String = "",
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = application.getSharedPreferences("session", 0)
    private val _state = MutableStateFlow(
        UiState(
            backendUrl = prefs.getString("backendUrl", "") ?: "",
            username = prefs.getString("username", "") ?: "",
            signedIn = prefs.getString("token", null) != null,
        ),
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    val player: ExoPlayer = ExoPlayer.Builder(application).build().also { exo ->
        exo.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                val name = when (playbackState) {
                    Player.STATE_IDLE -> "idle"
                    Player.STATE_BUFFERING -> "buffering"
                    Player.STATE_READY -> "ready"
                    else -> "ended"
                }
                Log.i(TAG, "state=$name position=${exo.currentPosition}")
                _state.update { it.copy(playerState = name) }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _state.update { it.copy(isPlaying = isPlaying) }
            }

            override fun onPlayerError(error: PlaybackException) {
                Log.e(TAG, "player error ${error.errorCodeName}", error)
                _state.update { it.copy(message = "${error.errorCodeName}: ${error.cause?.message ?: error.message}") }
            }

            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                Log.i(TAG, "discontinuity reason=$reason ${oldPosition.positionMs} -> ${newPosition.positionMs}")
            }
        })
    }

    private var backend: BackendClient? = null
    private var loaded: LoadedVideo? = null
    private var poll: Job? = null

    private fun backendClient(): BackendClient {
        val url = _state.value.backendUrl.trim()
        val client = backend?.takeIf { it.baseUrl == url.trimEnd('/') } ?: BackendClient(
            url,
            nsigBaseUrl = BuildConfig.NSIG_URL.ifEmpty { null },
        )
        client.sessionToken = prefs.getString("token", null) ?: client.sessionToken
        backend = client
        return client
    }

    fun setBackendUrl(value: String) = _state.update { it.copy(backendUrl = value) }
    fun setUsername(value: String) = _state.update { it.copy(username = value) }
    fun setVideoId(value: String) = _state.update { it.copy(videoId = value) }

    /** Debug builds can start with a session token already issued (the 1 GiB sign-in is measured separately). */
    fun adoptToken(url: String, token: String) {
        prefs.edit().putString("backendUrl", url).putString("token", token).apply()
        _state.update { it.copy(backendUrl = url, signedIn = true) }
    }

    fun signIn(password: CharArray) {
        val s = _state.value
        _state.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            val started = System.currentTimeMillis()
            val result = withContext(Dispatchers.IO) {
                try {
                    val client = BackendClient(s.backendUrl.trim(), nsigBaseUrl = BuildConfig.NSIG_URL.ifEmpty { null })
                    client.login(s.username.trim(), password)
                    backend = client
                    Result.success(client.sessionToken!!)
                } catch (t: Throwable) {
                    Result.failure(t)
                } finally {
                    password.fill('\u0000')
                }
            }
            val took = System.currentTimeMillis() - started
            result.onSuccess { token ->
                Log.i(TAG, "signed in in $took ms")
                prefs.edit().putString("backendUrl", s.backendUrl.trim()).putString("username", s.username.trim()).putString("token", token).apply()
                _state.update { it.copy(busy = false, signedIn = true) }
            }.onFailure { e ->
                Log.e(TAG, "sign-in failed after $took ms: ${e.javaClass.simpleName}")
                _state.update { it.copy(busy = false, message = "${e.javaClass.simpleName}: ${e.message ?: "sign-in failed"}") }
            }
        }
    }

    fun signOut() {
        stop()
        prefs.edit().remove("token").apply()
        _state.update { it.copy(signedIn = false) }
    }

    fun play() {
        val id = _state.value.videoId.trim()
        if (id.isEmpty()) return
        stop()
        _state.update { it.copy(busy = true, message = null, title = null) }
        viewModelScope.launch {
            val started = System.currentTimeMillis()
            val result = withContext(Dispatchers.IO) {
                runCatching { VideoLoader(backendClient(), log = { Log.i(TAG, it) }).load(id, debugReplay(id)) }
            }
            result.onSuccess { video ->
                Log.i(TAG, "loaded ${video.videoId} in ${System.currentTimeMillis() - started} ms: ${video.video.height}p itag ${video.video.itag}, audio itag ${video.audio.itag}")
                loaded = video
                video.session.start()
                player.setMediaSource(SabrMediaSource.create(video.session, video.videoId, video.durationMs))
                player.prepare()
                player.playWhenReady = true
                _state.update {
                    it.copy(
                        busy = false,
                        title = video.title,
                        durationMs = video.durationMs,
                        heights = video.videoFormats.map { f -> f.height }.distinct(),
                        height = video.video.height,
                    )
                }
                startPolling(video)
            }.onFailure { e ->
                Log.e(TAG, "load failed: ${e.javaClass.simpleName}: ${e.message}")
                _state.update { it.copy(busy = false, message = e.message ?: e.javaClass.simpleName) }
            }
        }
    }

    /**
     * Debug builds only: a player response saved by the probe (`player-<id>.json` in the app's files,
     * pushed with `run-as`) stands in for `/player`, so a test run spends no video load.
     */
    private fun debugReplay(videoId: String): ReplayedPlayer? {
        if (!BuildConfig.DEBUG) return null
        val file = java.io.File(getApplication<Application>().filesDir, "player-$videoId.json")
        if (!file.exists()) return null
        val o = kotlinx.serialization.json.Json.parseToJsonElement(file.readText()).let { it as kotlinx.serialization.json.JsonObject }
        fun str(k: String) = (o[k] as? kotlinx.serialization.json.JsonPrimitive)?.content
        Log.i(TAG, "replaying a saved player response (no video load)")
        return ReplayedPlayer(str("response")!!, str("clientVersion")!!, str("visitorData")!!, str("osName"), str("osVersion"), str("playerId")!!)
    }

    private fun startPolling(video: LoadedVideo) {
        poll?.cancel()
        poll = viewModelScope.launch {
            while (true) {
                video.session.reportPlayhead(player.currentPosition)
                _state.update { it.copy(positionMs = player.currentPosition, bufferedMs = player.bufferedPosition) }
                delay(500)
            }
        }
    }

    fun togglePlay() {
        if (player.isPlaying) player.pause() else player.play()
    }

    fun seekTo(ms: Long) {
        Log.i(TAG, "seek ${player.currentPosition} -> $ms")
        player.seekTo(ms)
    }

    /** Switches the video format: a new source for the same session, resumed where the player is. */
    fun selectHeight(height: Int) {
        val video = loaded ?: return
        val format: SabrFormat = video.videoFormats.firstOrNull { it.height == height } ?: return
        val position = player.currentPosition
        Log.i(TAG, "quality ${_state.value.height}p -> ${height}p at $position")
        val generation = video.session.switchVideo(format, position)
        player.setMediaSource(SabrMediaSource.create(video.session, video.videoId, video.durationMs, generation), position)
        player.prepare()
        _state.update { it.copy(height = height) }
    }

    private fun stop() {
        poll?.cancel()
        player.stop()
        player.clearMediaItems()
        loaded?.session?.close()
        loaded = null
    }

    override fun onCleared() {
        stop()
        player.release()
    }
}
