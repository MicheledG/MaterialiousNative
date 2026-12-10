package it.micheledg.materialious.app

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import it.micheledg.materialious.BuildConfig
import it.micheledg.materialious.network.BackendClient
import it.micheledg.materialious.player.playback.ReplayedPlayer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import it.micheledg.materialious.player.PlayerEnvironment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "MatApp"

data class UiState(
    val backendUrl: String = "",
    val username: String = "",
    val signedIn: Boolean = false,
    val busy: Boolean = false,
    val videoId: String = "",
    /** The video being played; null shows the form. */
    val playing: String? = null,
    val message: String? = null,
)

/** Prototype shell: sign in, type a video id, hand it to the player module. M1 replaces it. */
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

    private var backend: BackendClient? = null

    private fun backendClient(): BackendClient {
        val url = _state.value.backendUrl.trim()
        val client = backend?.takeIf { it.baseUrl == url.trimEnd('/') } ?: BackendClient(url)
        client.sessionToken = prefs.getString("token", null) ?: client.sessionToken
        backend = client
        return client
    }

    /** What the player module needs for one video. */
    fun environment(): PlayerEnvironment {
        val files = getApplication<Application>().filesDir
        if (!BuildConfig.DEBUG) return PlayerEnvironment(backendClient())
        // Debug builds keep the answer of a live load in the app's files and replay it, so a test run
        // spends no video load; fixtures (scrubbed) are pulled with `run-as`.
        return PlayerEnvironment(
            backendClient(),
            replay = { id ->
                val f = java.io.File(files, "player-$id.json")
                if (!f.exists()) null else {
                    val o = Json.parseToJsonElement(f.readText()).jsonObject
                    fun str(k: String) = o[k]?.jsonPrimitive?.contentOrNull
                    Log.i(TAG, "replaying a saved player response (no video load)")
                    ReplayedPlayer(str("response")!!, str("clientVersion")!!, str("visitorData")!!, str("osName"), str("osVersion"), str("playerId")!!)
                }
            },
            saveReplay = { id, r ->
                java.io.File(files, "player-$id.json").writeText(
                    buildJsonObject {
                        put("response", r.responseText); put("clientVersion", r.clientVersion); put("visitorData", r.visitorData)
                        r.osName?.let { put("osName", it) }; r.osVersion?.let { put("osVersion", it) }; put("playerId", r.playerId)
                    }.toString(),
                )
            },
            recordFixture = { name, content -> java.io.File(files, "fixtures").also { it.mkdirs() }.resolve(name).writeText(content) },
        )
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
            val result = withContext(Dispatchers.IO) {
                try {
                    val client = BackendClient(s.backendUrl.trim())
                    client.login(s.username.trim(), password)
                    backend = client
                    Result.success(client.sessionToken!!)
                } catch (t: Throwable) {
                    Result.failure(t)
                } finally {
                    password.fill('\u0000')
                }
            }
            result.onSuccess { token ->
                prefs.edit().putString("backendUrl", s.backendUrl.trim()).putString("username", s.username.trim()).putString("token", token).apply()
                _state.update { it.copy(busy = false, signedIn = true) }
            }.onFailure { e ->
                _state.update { it.copy(busy = false, message = "${e.javaClass.simpleName}: ${e.message ?: "sign-in failed"}") }
            }
        }
    }

    fun signOut() {
        prefs.edit().remove("token").apply()
        _state.update { it.copy(signedIn = false, playing = null) }
    }

    fun play() {
        val id = _state.value.videoId.trim()
        if (id.isNotEmpty()) _state.update { it.copy(playing = id) }
    }

    fun closePlayer() = _state.update { it.copy(playing = null) }
}
