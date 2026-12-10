package it.micheledg.materialious.app

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import it.micheledg.materialious.network.BackendClient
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
    fun environment() = PlayerEnvironment(backendClient(), log = { Log.i(TAG, it) })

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
