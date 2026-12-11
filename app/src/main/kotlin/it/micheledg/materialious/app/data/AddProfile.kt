package it.micheledg.materialious.app.data

import it.micheledg.materialious.app.profiles.Credentials
import it.micheledg.materialious.app.profiles.Profile
import it.micheledg.materialious.app.profiles.ProfileRegistry
import it.micheledg.materialious.app.profiles.ServerUrl
import it.micheledg.materialious.network.AccountClient
import it.micheledg.materialious.network.Argon2
import it.micheledg.materialious.network.BouncyArgon2
import it.micheledg.materialious.network.PasswordKeys
import it.micheledg.materialious.network.PasswordSignIn
import it.micheledg.materialious.network.ServerConfig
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

enum class AddProblem { BadAddress, Unreachable, NotMaterialious, NoSignIn, Network }

enum class SignInMethod { Code, Password }

enum class PasswordProblem { Wrong, WrongCode, Captcha, Network }

sealed interface AddState {
    data class Server(val busy: Boolean = false, val problem: AddProblem? = null) : AddState

    /** The code this device shows; [code] is empty while a new one is being made. */
    data class Code(val server: String, val code: String, val expiresAtMillis: Long, val canUsePassword: Boolean = false) : AddState

    /**
     * The password form. [busy] is the derivation and the sign-in under way; [needsTwoFactor] swaps
     * the form for the six digit code the account asks for.
     */
    data class Password(
        val server: String,
        val busy: Boolean = false,
        val needsTwoFactor: Boolean = false,
        val problem: PasswordProblem? = null,
        val canUseCode: Boolean = false,
    ) : AddState

    data class Added(val profile: Profile) : AddState
}

/**
 * Adding an account. The server is probed (`GET /api/config`), then the account is reached in
 * either of two ways the server allows:
 *
 * - Quick Connect, receiving side: the device asks for a code and shows it, a signed-in device
 *   approves it. A code lasts five minutes; an expired one is replaced by a fresh one.
 * - Password: the login hash (Argon2id, 1 GiB) and the decryption key are derived on this device,
 *   off the main thread, then the sign-in, the second factor when the account has one, and the
 *   master key opened with the decryption key.
 */
class AddProfileController(
    private val scope: CoroutineScope,
    private val registry: ProfileRegistry,
    private val http: OkHttpClient,
    private val clock: () -> Long = System::currentTimeMillis,
    private val pollMillis: Long = 2_500,
    private val argon: Argon2 = BouncyArgon2,
    /** Called with what stopped a sign-in, for the debug log; never with a password. */
    private val onProblem: (String, Throwable) -> Unit = { _, _ -> },
    /** Timings of the steps, for the debug log. */
    private val onStep: (String) -> Unit = {},
    private val client: (String) -> AccountClient = { AccountClient(it, null, http) },
) {
    private val _state = MutableStateFlow<AddState>(AddState.Server())
    val state: StateFlow<AddState> = _state.asStateFlow()
    private var job: Job? = null
    private var server: String? = null
    private var config: ServerConfig? = null
    private var keys: PasswordKeys? = null
    private var activeCode: String? = null

    private val canUseCode get() = config?.let { it.internalAuth && it.quickConnect } == true
    private val canUsePassword get() = config?.internalAuth == true

    fun connect(address: String) {
        val normalized = ServerUrl.normalize(address)
        if (normalized == null) {
            _state.value = AddState.Server(problem = AddProblem.BadAddress)
            return
        }
        _state.value = AddState.Server(busy = true)
        job?.cancel()
        job = scope.launch {
            val account = client(normalized)
            val found = try {
                withContext(Dispatchers.IO) { account.config() }
            } catch (e: Exception) {
                _state.value = AddState.Server(problem = if (e is java.io.IOException && e !is it.micheledg.materialious.network.BackendException) AddProblem.Unreachable else AddProblem.NotMaterialious)
                return@launch
            }
            when {
                !found.isMaterialious -> _state.value = AddState.Server(problem = AddProblem.NotMaterialious)
                !found.internalAuth -> _state.value = AddState.Server(problem = AddProblem.NoSignIn)
                else -> {
                    server = normalized
                    config = found
                    if (found.quickConnect) showCodes(normalized, account) else showPassword()
                }
            }
        }
    }

    /** The segmented switch of the sign-in screen. */
    fun select(method: SignInMethod) {
        val s = server ?: return
        val current = _state.value
        when {
            method == SignInMethod.Code && current is AddState.Password && canUseCode -> {
                job?.cancel()
                wipeKeys()
                job = scope.launch { showCodes(s, client(s)) }
            }
            method == SignInMethod.Password && current is AddState.Code && canUsePassword -> {
                job?.cancel()
                forgetCode()
                showPassword()
            }
        }
    }

    private fun showPassword() {
        _state.value = AddState.Password(server!!, canUseCode = canUseCode)
    }

    /** Derives the account's keys and signs in; a second factor, when asked for, is [submitTwoFactor]. */
    fun signIn(username: String, password: CharArray) {
        val s = server ?: return
        val name = username.trim()
        if (name.isEmpty() || password.isEmpty() || (_state.value as? AddState.Password)?.busy == true) {
            password.fill('\u0000')
            return
        }
        _state.value = AddState.Password(s, busy = true, canUseCode = canUseCode)
        job?.cancel()
        job = scope.launch {
            val account = client(s)
            try {
                val t0 = System.nanoTime()
                val derived = withContext(Dispatchers.Default) { account.deriveKeys(name, password, argon) }
                onStep("keys derived in ${(System.nanoTime() - t0) / 1_000_000} ms")
                keys = derived
                attempt(account, derived, null)
            } catch (e: Throwable) {
                // Errors too (a missing native library, no memory for the 1 GiB Argon2id): an error screen, never a crash.
                if (e is kotlinx.coroutines.CancellationException) throw e
                onProblem("password sign-in", e)
                _state.value = AddState.Password(s, problem = PasswordProblem.Network, canUseCode = canUseCode)
            } finally {
                password.fill('\u0000')
            }
        }
    }

    fun submitTwoFactor(code: String) {
        val s = server ?: return
        val derived = keys ?: return
        if (!Regex("[0-9]{6}").matches(code)) return
        _state.value = AddState.Password(s, busy = true, needsTwoFactor = true, canUseCode = canUseCode)
        job?.cancel()
        job = scope.launch {
            try {
                attempt(client(s), derived, code)
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                onProblem("second factor", e)
                _state.value = AddState.Password(s, needsTwoFactor = true, problem = PasswordProblem.Network, canUseCode = canUseCode)
            }
        }
    }

    private suspend fun attempt(account: AccountClient, derived: PasswordKeys, twoFactor: String?) {
        val s = server ?: return
        val t0 = System.nanoTime()
        val result = withContext(Dispatchers.IO) { account.passwordLogin(derived, config?.captchaDisabled == true, twoFactor) }
        onStep("login answered in ${(System.nanoTime() - t0) / 1_000_000} ms (captcha included)")
        when (result) {
            is PasswordSignIn.Success -> {
                wipeKeys()
                finish(s, result.token, result.masterKey, derived.username, account)
            }
            PasswordSignIn.TwoFactorRequired ->
                _state.value = AddState.Password(s, needsTwoFactor = true, canUseCode = canUseCode)
            PasswordSignIn.Rejected -> if (twoFactor != null) {
                _state.value = AddState.Password(s, needsTwoFactor = true, problem = PasswordProblem.WrongCode, canUseCode = canUseCode)
            } else {
                wipeKeys()
                _state.value = AddState.Password(s, problem = PasswordProblem.Wrong, canUseCode = canUseCode)
            }
            PasswordSignIn.CaptchaRefused ->
                _state.value = AddState.Password(s, needsTwoFactor = twoFactor != null, problem = PasswordProblem.Captcha, canUseCode = canUseCode)
        }
    }

    private fun wipeKeys() {
        keys?.wipe()
        keys = null
    }

    private suspend fun showCodes(server: String, account: AccountClient) {
        while (scope.isActive) {
            val pairing: QuickConnectPairing = try {
                withContext(Dispatchers.IO) { account.startQuickConnect() }
            } catch (e: Exception) {
                _state.value = AddState.Server(problem = AddProblem.Network)
                return
            }
            activeCode = pairing.code
            _state.value = AddState.Code(server, pairing.code, pairing.expiresAtMillis, canUsePassword = canUsePassword)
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

    /** Asks the server to forget the code this device was showing. */
    private fun forgetCode() {
        val s = server
        val code = activeCode
        activeCode = null
        if (s != null && code != null) scope.launch(Dispatchers.IO) { runCatching { client(s).cancelQuickConnect(code) } }
    }

    /** Leaves the sign-in screen: forgets the code and the derived keys. */
    fun stop() {
        job?.cancel()
        wipeKeys()
        if (_state.value is AddState.Code) forgetCode()
    }

    fun back() {
        job?.cancel()
        if (_state.value is AddState.Code) forgetCode()
        wipeKeys()
        server = null
        config = null
        _state.value = AddState.Server()
    }
}
