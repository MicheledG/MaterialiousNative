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
import it.micheledg.materialious.network.CodeRenewal
import it.micheledg.materialious.network.Minted
import it.micheledg.materialious.network.QuickConnectPairing
import it.micheledg.materialious.network.QuickConnectPhase
import it.micheledg.materialious.network.ReceiverRegistration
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

enum class AddProblem { BadAddress, Unreachable, NotMaterialious, NoSignIn, Network, CodeExpired, CodeUsed }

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

    /** A code a signed-in device shows was joined (from its QR code); this device waits for that device to send the sign-in. */
    data class Joining(val server: String, val expiresAtMillis: Long) : AddState

    data class Added(val profile: Profile) : AddState
}

/**
 * Adding an account. The server is probed (`GET /api/config`), then the account is reached in
 * either of two ways the server allows:
 *
 * - Quick Connect, receiving side: the device asks for a code and shows it, a signed-in device
 *   approves it. A code lasts five minutes; a new one replaces it as it runs out ([CodeRenewal]: it
 *   pauses while the app is in the background, backs off when the server fails, never mints faster
 *   than every ten seconds).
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
    private var renewal: CodeRenewal<QuickConnectPairing>? = null
    @Volatile private var hidden = false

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

    /** The app left the screen (false) or came back (true): nobody looks at the code while it is away, so none is made. */
    fun visible(visible: Boolean) {
        hidden = !visible
        if (visible) renewal?.wake()
    }

    private suspend fun showCodes(server: String, account: AccountClient) {
        stopRenewal()
        var pairing: QuickConnectPairing? = null
        var failedFirst = false
        var made: CodeRenewal<QuickConnectPairing>? = null
        made = CodeRenewal(
            scope = scope,
            mint = {
                runCatching { withContext(Dispatchers.IO) { account.startQuickConnect() } }.getOrNull()?.let { Minted(it, it.expiresAtMillis) }
            },
            onCode = { minted ->
                val old = pairing
                pairing = minted.value
                activeCode = minted.value.code
                _state.value = AddState.Code(server, minted.value.code, minted.value.expiresAtMillis, canUsePassword = canUsePassword)
                if (old != null) scope.launch(Dispatchers.IO) { runCatching { account.cancelQuickConnect(old.code) } }
            },
            onDiscard = { late -> scope.launch(Dispatchers.IO) { runCatching { account.cancelQuickConnect(late.value.code) } } },
            onFail = {
                // A first code that cannot be had is an error screen; a later one keeps the code on show and tries again.
                if (pairing == null) { failedFirst = true; made?.stop(); _state.value = AddState.Server(problem = AddProblem.Network) }
            },
            hidden = { hidden },
            now = clock,
            leadMs = 1_500,
        )
        renewal = made
        made.start()
        while (scope.isActive && !failedFirst) {
            delay(pollMillis)
            val current = pairing
            if (current == null || hidden) continue
            val credentials = try {
                withContext(Dispatchers.IO) { account.pollQuickConnect(current) }
            } catch (e: Exception) {
                null
            }
            if (credentials != null) {
                made.stop()
                finish(server, credentials.token, credentials.masterKey, credentials.username, account)
                return
            }
            val alive = try { withContext(Dispatchers.IO) { account.quickConnectAlive(current.code) } } catch (e: Exception) { true }
            if (!alive && pairing === current) made.renewNow()
        }
    }

    private fun stopRenewal() {
        renewal?.stop()
        renewal = null
    }

    /**
     * A `/link` address of a signed-in device's code was opened while nobody is signed in here: this device takes the
     * sign-in the device sends. True when the link is dealt with (joined, or refused with a problem on the server screen);
     * false when a screen is waiting for a sign-in instead (a TV): the sign-in screen opens and the link waits for it.
     */
    suspend fun join(address: String, code: String): Boolean {
        val normalized = ServerUrl.normalize(address) ?: run { _state.value = AddState.Server(problem = AddProblem.BadAddress); return true }
        job?.cancel()
        stopRenewal()
        wipeKeys()
        _state.value = AddState.Server(busy = true)
        val account = client(normalized)
        fun refuse(problem: AddProblem): Boolean { _state.value = AddState.Server(problem = problem); return true }
        val found = try {
            withContext(Dispatchers.IO) { account.config() }
        } catch (e: Exception) {
            return refuse(if (e is java.io.IOException && e !is it.micheledg.materialious.network.BackendException) AddProblem.Unreachable else AddProblem.NotMaterialious)
        }
        if (!found.isMaterialious) return refuse(AddProblem.NotMaterialious)
        if (!found.internalAuth || !found.quickConnect) return refuse(AddProblem.NoSignIn)
        val status = try {
            withContext(Dispatchers.IO) { account.quickConnectStatus(code) }
        } catch (e: Exception) {
            return refuse(AddProblem.Network)
        }
        if (status == null || status.phase == QuickConnectPhase.Completed) return refuse(AddProblem.CodeExpired)
        if (status.phase == QuickConnectPhase.Awaiting) {
            // A screen waits for a sign-in: this device has none to give. Signing in first is the way on.
            connect(normalized)
            return false
        }
        server = normalized
        config = found
        // The server does not say when the code ends; the longest one lives is five minutes.
        val expires = clock() + QUICK_CONNECT_LIFE_MILLIS
        val registration = try {
            withContext(Dispatchers.IO) { account.registerQuickConnectReceiver(code, expires, found.captchaDisabled) }
        } catch (e: Exception) {
            return refuse(AddProblem.Network)
        }
        when (registration) {
            ReceiverRegistration.NotFound -> return refuse(AddProblem.CodeExpired)
            ReceiverRegistration.Taken -> return refuse(AddProblem.CodeUsed)
            ReceiverRegistration.CaptchaRefused -> return refuse(AddProblem.Network)
            is ReceiverRegistration.Registered -> {
                val pairing = registration.pairing
                _state.value = AddState.Joining(normalized, expires)
                job = scope.launch {
                    while (scope.isActive && clock() < expires) {
                        delay(pollMillis)
                        if (hidden) continue
                        val credentials = try { withContext(Dispatchers.IO) { account.pollQuickConnect(pairing) } } catch (e: Exception) { null }
                        if (credentials != null) { finish(normalized, credentials.token, credentials.masterKey, credentials.username, account); return@launch }
                        val alive = try { withContext(Dispatchers.IO) { account.quickConnectAlive(pairing.code) } } catch (e: Exception) { true }
                        if (!alive) break
                    }
                    _state.value = AddState.Server(problem = AddProblem.CodeExpired)
                }
                return true
            }
        }
    }

    private suspend fun finish(server: String, token: String, masterKey: String, username: String?, account: AccountClient) {
        val session = AccountClient(server, token, http)
        val name = username?.takeIf { it.isNotBlank() } ?: runCatching { withContext(Dispatchers.IO) { session.me() } }.getOrNull() ?: server
        _state.value = AddState.Added(registry.add(server, name, Credentials(token, masterKey)))
    }

    /** Asks the server to forget the code this device was showing. */
    private fun forgetCode() {
        stopRenewal()
        val s = server
        val code = activeCode
        activeCode = null
        if (s != null && code != null) scope.launch(Dispatchers.IO) { runCatching { client(s).cancelQuickConnect(code) } }
    }

    /** Leaves the sign-in screen: forgets the code and the derived keys. */
    fun stop() {
        job?.cancel()
        stopRenewal()
        wipeKeys()
        if (_state.value is AddState.Code) forgetCode()
    }

    fun back() {
        job?.cancel()
        stopRenewal()
        if (_state.value is AddState.Code) forgetCode()
        wipeKeys()
        server = null
        config = null
        _state.value = AddState.Server()
    }
}

/** A Quick Connect code lives five minutes on the server. */
private const val QUICK_CONNECT_LIFE_MILLIS = 5 * 60 * 1000L
