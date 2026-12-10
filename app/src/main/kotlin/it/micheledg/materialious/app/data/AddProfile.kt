package it.micheledg.materialious.app.data

import it.micheledg.materialious.app.profiles.Credentials
import it.micheledg.materialious.app.profiles.Profile
import it.micheledg.materialious.app.profiles.ProfileRegistry
import it.micheledg.materialious.app.profiles.ServerUrl
import it.micheledg.materialious.network.AccountClient
import it.micheledg.materialious.network.QuickConnectPairing
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

enum class AddProblem { BadAddress, Unreachable, NotMaterialious, NoQuickConnect, Network }

sealed interface AddState {
    data class Server(val busy: Boolean = false, val problem: AddProblem? = null) : AddState
    /** The code this device shows; [code] is empty while a new one is being made. */
    data class Code(val server: String, val code: String, val expiresAtMillis: Long) : AddState
    data class Added(val profile: Profile) : AddState
}

/**
 * Adding an account: the server is probed (`GET /api/config`), the device asks it for a code
 * (Quick Connect, receiving side) and shows it, and a signed-in device approves it. A code lasts
 * five minutes; an expired one is replaced by a fresh one without asking anything.
 */
class AddProfileController(
    private val scope: CoroutineScope,
    private val registry: ProfileRegistry,
    private val http: OkHttpClient,
    private val clock: () -> Long = System::currentTimeMillis,
    private val pollMillis: Long = 2_500,
    private val client: (String) -> AccountClient = { AccountClient(it, null, http) },
) {
    private val _state = MutableStateFlow<AddState>(AddState.Server())
    val state: StateFlow<AddState> = _state.asStateFlow()
    private var job: Job? = null

    fun connect(address: String) {
        val server = ServerUrl.normalize(address)
        if (server == null) {
            _state.value = AddState.Server(problem = AddProblem.BadAddress)
            return
        }
        _state.value = AddState.Server(busy = true)
        job?.cancel()
        job = scope.launch {
            val account = client(server)
            val config = try {
                withContext(Dispatchers.IO) { account.config() }
            } catch (e: Exception) {
                _state.value = AddState.Server(problem = if (e is java.io.IOException && e !is it.micheledg.materialious.network.BackendException) AddProblem.Unreachable else AddProblem.NotMaterialious)
                return@launch
            }
            when {
                !config.isMaterialious -> _state.value = AddState.Server(problem = AddProblem.NotMaterialious)
                !config.internalAuth || !config.quickConnect -> _state.value = AddState.Server(problem = AddProblem.NoQuickConnect)
                else -> showCodes(server, account)
            }
        }
    }

    private suspend fun showCodes(server: String, account: AccountClient) {
        while (scope.isActive) {
            val pairing: QuickConnectPairing = try {
                withContext(Dispatchers.IO) { account.startQuickConnect() }
            } catch (e: Exception) {
                _state.value = AddState.Server(problem = AddProblem.Network)
                return
            }
            _state.value = AddState.Code(server, pairing.code, pairing.expiresAtMillis)
            while (scope.isActive && clock() < pairing.expiresAtMillis) {
                delay(pollMillis)
                val credentials = try {
                    withContext(Dispatchers.IO) { account.pollQuickConnect(pairing) }
                } catch (e: Exception) {
                    null
                }
                if (credentials != null) {
                    finish(server, credentials.token, credentials.masterKey, credentials.username, account)
                    return
                }
                val alive = try { withContext(Dispatchers.IO) { account.quickConnectAlive(pairing.code) } } catch (e: Exception) { true }
                if (!alive) break
            }
            withContext(Dispatchers.IO) { account.cancelQuickConnect(pairing.code) }
        }
    }

    private suspend fun finish(server: String, token: String, masterKey: String, username: String?, account: AccountClient) {
        val session = AccountClient(server, token, http)
        val name = username?.takeIf { it.isNotBlank() } ?: runCatching { withContext(Dispatchers.IO) { session.me() } }.getOrNull() ?: server
        _state.value = AddState.Added(registry.add(server, name, Credentials(token, masterKey)))
    }

    /** Leaves the code screen: asks the server to forget the code. */
    fun stop() {
        job?.cancel()
        val s = _state.value
        if (s is AddState.Code) scope.launch(Dispatchers.IO) { runCatching { client(s.server).cancelQuickConnect(s.code) } }
    }

    fun back() {
        job?.cancel()
        _state.value = AddState.Server()
    }
}
