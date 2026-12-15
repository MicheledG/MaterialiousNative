package it.micheledg.materialious.app.data

import it.micheledg.materialious.app.profiles.MemorySecrets
import it.micheledg.materialious.app.profiles.MemoryStorage
import it.micheledg.materialious.app.profiles.ProfileRegistry
import it.micheledg.materialious.network.AccountClient
import it.micheledg.materialious.network.Argon2
import it.micheledg.materialious.network.BouncyArgon2
import it.micheledg.materialious.network.Sodium
import it.micheledg.materialious.network.SodiumBase64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The server is a fake behind OkHttp's interceptor chain: no sockets, same client code. */
class AddProfileControllerTest {
    private val scope = CoroutineScope(Dispatchers.Default)
    private val registry = ProfileRegistry(MemoryStorage(), MemorySecrets())

    @After fun stop() = scope.cancel()

    private fun reply(chain: Interceptor.Chain, code: Int, body: String): Response =
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("x")
            .body(body.toResponseBody("application/json".toMediaType())).build()

    private fun controller(argon: Argon2 = BouncyArgon2, route: (path: String, body: String) -> Pair<Int, String>): AddProfileController {
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val buffer = okio.Buffer().also { b -> chain.request().body?.writeTo(b) }
            val (code, text) = route(chain.request().url.encodedPath, buffer.readUtf8())
            reply(chain, code, text)
        }.build()
        return AddProfileController(scope, registry, http, pollMillis = 20, argon = argon, client = { AccountClient(it, null, http) })
    }

    private suspend fun AddProfileController.until(check: (AddState) -> Boolean): AddState {
        try { withTimeout(10_000) { while (!check(state.value)) delay(10) } } catch (e: kotlinx.coroutines.TimeoutCancellationException) { throw AssertionError("stuck at ${state.value}") }
        return state.value
    }

    @Test
    fun `a server that is not Materialious or allows no sign-in is refused`() = runBlocking {
        var config = """{"backend":"invidious"}"""
        val c = controller { _, _ -> 200 to config }
        c.connect("https://other.example.org")
        assertEquals(AddProblem.NotMaterialious, (c.until { it is AddState.Server && it.problem != null } as AddState.Server).problem)
        config = """{"backend":"materialious","internalAuth":false,"quickConnect":false}"""
        c.connect("https://other.example.org")
        assertEquals(AddProblem.NoSignIn, (c.until { it is AddState.Server && it.problem == AddProblem.NoSignIn } as AddState.Server).problem)
        c.connect("not a url")
        assertEquals(AddProblem.BadAddress, (c.state.value as AddState.Server).problem)
    }

    @Test
    fun `a server without quick connect goes straight to the password form`() = runBlocking {
        val c = controller { _, _ -> 200 to """{"backend":"materialious","internalAuth":true,"quickConnect":false}""" }
        c.connect("https://yt.example.org")
        val form = c.until { it is AddState.Password } as AddState.Password
        assertEquals(false, form.canUseCode)
    }

    @Test
    fun `shows a code, then adds the profile from what the approving device sends`() = runBlocking {
        var publicKey: ByteArray? = null
        var polls = 0
        val c = controller { path, body ->
            when {
                path == "/api/config" -> 200 to """{"backend":"materialious","internalAuth":true,"quickConnect":true}"""
                path == "/api/user/quickConnect/pair" -> {
                    publicKey = SodiumBase64.decode(Regex("\"publicKey\":\"([^\"]+)\"").find(body)!!.groupValues[1])
                    200 to """{"code":"K7M2Q9XA","expires":"${java.time.Instant.now().plusSeconds(300)}"}"""
                }
                path.endsWith("/credentials") -> if (++polls < 3) 404 to "" else {
                    val plain = """{"token":"session-1","masterKey":"${SodiumBase64.encode(Sodium.randomBytes(32))}","username":"alice"}"""
                    200 to """{"cipher":"${SodiumBase64.encode(Sodium.sealBox(plain.toByteArray(), publicKey!!))}"}"""
                }
                path.startsWith("/api/user/quickConnect/K7M2Q9XA") -> 200 to """{"status":"pending"}"""
                else -> 404 to ""
            }
        }
        c.connect("https://yt.example.org")
        val code = c.until { it is AddState.Code } as AddState.Code
        assertEquals("K7M2Q9XA", code.code)
        val added = c.until { it is AddState.Added } as AddState.Added
        assertEquals("alice", added.profile.username)
        assertEquals("session-1", registry.credentials(added.profile.id)!!.token)
        assertTrue(registry.state.value.activeId == added.profile.id)
    }

    /** A cheap stand-in for Argon2id that remembers what it was asked, so the test sees the limits without 1 GiB. */
    private class FakeArgon : Argon2 {
        val calls = java.util.Collections.synchronizedList(mutableListOf<Triple<Int, Int, String>>())
        override fun hash(password: ByteArray, salt: ByteArray, passes: Int, memoryKiB: Int, length: Int): ByteArray {
            calls += Triple(passes, memoryKiB, password.toString(Charsets.UTF_8))
            return java.security.MessageDigest.getInstance("SHA-256").digest(salt + passes.toByte() + password)
        }
    }

    private class PasswordServer(val twoFactor: Boolean) {
        /** The server's own copy of the derivation, so the test's recording sees the client's calls only. */
        val argon = FakeArgon()
        val loginSalt = ByteArray(16) { 1 }
        val keySalt = ByteArray(16) { 2 }
        val master = ByteArray(32) { it.toByte() }
        val nonce = ByteArray(24) { 7 }
        var logins = 0
        var captchaFetches = 0

        fun route(path: String, body: String): Pair<Int, String> = when {
            path == "/api/config" -> 200 to """{"backend":"materialious","internalAuth":true,"quickConnect":true,"captchaDisabled":false}"""
            path == "/api/user/alice/public" ->
                200 to """{"passwordSalt":"${SodiumBase64.encode(loginSalt)}","decryptionKeySalt":"${SodiumBase64.encode(keySalt)}"}"""
            path == "/api/captcha" -> { captchaFetches++; 200 to "{}" }
            path == "/api/user/quickConnect/pair" -> 200 to """{"code":"K7M2Q9XA","expires":"${java.time.Instant.now().plusSeconds(300)}"}"""
            path.endsWith("/credentials") -> 404 to ""
            path.startsWith("/api/user/quickConnect/") -> 200 to "{}"
            path == "/api/user/login" -> {
                logins++
                val expected = SodiumBase64.encode(argon.hash("hunter2".toByteArray(), loginSalt, 4, 1048576, 32))
                val sent = Regex("\"passwordHash\":\"([^\"]+)\"").find(body)?.groupValues?.get(1)
                when {
                    sent != expected -> 404 to ""
                    twoFactor && !body.contains("\"twoFactorToken\":\"123456\"") ->
                        if (body.contains("twoFactorToken")) 401 to """{"message":"Invalid authentication code"}""" else 401 to """{"error":"two_factor_required"}"""
                    else -> {
                        val key = argon.hash("hunter2".toByteArray(), keySalt, 2, 65536, 32)
                        200 to """{"token":"session-9","masterKeyCipher":"${SodiumBase64.encode(Sodium.secretBox(master, nonce, key))}","masterKeyNonce":"${SodiumBase64.encode(nonce)}"}"""
                    }
                }
            }
            else -> 404 to ""
        }
    }

    @Test
    fun `password sign-in derives both keys with the web client's limits and stores the master key`() = runBlocking {
        val argon = FakeArgon()
        val server = PasswordServer(twoFactor = false)
        val c = controller(argon, server::route)
        c.connect("https://yt.example.org")
        c.until { it is AddState.Code }
        c.select(SignInMethod.Password)
        assertTrue((c.until { it is AddState.Password } as AddState.Password).canUseCode)
        argon.calls.clear()
        c.signIn("alice", "hunter2".toCharArray())
        val added = c.until { it is AddState.Added } as AddState.Added
        assertEquals("alice", added.profile.username)
        val stored = registry.credentials(added.profile.id)!!
        assertEquals("session-9", stored.token)
        assertEquals(SodiumBase64.encode(server.master), stored.masterKey)
        // The sensitive set for the login hash (4 passes, 1 GiB), the interactive set for the key (2 passes, 64 MiB).
        assertEquals(listOf(4 to 1048576, 2 to 65536), argon.calls.map { it.first to it.second }.sortedByDescending { it.first })
        assertEquals(1, server.captchaFetches)
    }

    @Test
    fun `an error from the native hash is a sign-in problem and not a crash`() = runBlocking {
        val failing = Argon2 { _, _, _, _, _ -> throw UnsatisfiedLinkError("Can't obtain peer field ID for class com.sun.jna.Pointer") }
        val c = controller(failing, PasswordServer(twoFactor = false)::route)
        c.connect("https://yt.example.org")
        c.until { it is AddState.Code }
        c.select(SignInMethod.Password)
        c.until { it is AddState.Password }
        c.signIn("alice", "hunter2".toCharArray())
        val form = c.until { it is AddState.Password && it.problem != null } as AddState.Password
        assertEquals(PasswordProblem.Network, form.problem)
        assertEquals(false, form.busy)
    }

    @Test
    fun `a wrong password reports it and asks nothing else`() = runBlocking {
        val argon = FakeArgon()
        val c = controller(argon, PasswordServer(twoFactor = false)::route)
        c.connect("https://yt.example.org")
        c.until { it is AddState.Code }
        c.select(SignInMethod.Password)
        c.until { it is AddState.Password }
        c.signIn("alice", "wrong".toCharArray())
        val form = c.until { it is AddState.Password && it.problem != null } as AddState.Password
        assertEquals(PasswordProblem.Wrong, form.problem)
        assertEquals(false, form.needsTwoFactor)
        assertEquals(0, registry.profiles.size)
    }

    @Test
    fun `two factor is asked after the password and the keys are derived only once`() = runBlocking {
        val argon = FakeArgon()
        val server = PasswordServer(twoFactor = true)
        val c = controller(argon, server::route)
        c.connect("https://yt.example.org")
        c.until { it is AddState.Code }
        c.select(SignInMethod.Password)
        c.until { it is AddState.Password }
        argon.calls.clear()
        c.signIn("alice", "hunter2".toCharArray())
        c.until { it is AddState.Password && it.needsTwoFactor && !it.busy }
        val derivations = argon.calls.size
        c.submitTwoFactor("654321")
        assertEquals(PasswordProblem.WrongCode, (c.until { it is AddState.Password && it.problem != null } as AddState.Password).problem)
        c.submitTwoFactor("123456")
        val added = c.until { it is AddState.Added } as AddState.Added
        assertEquals("alice", added.profile.username)
        assertEquals(derivations, argon.calls.size)
        assertEquals(3, server.logins)
    }

    @Test
    fun `switching to the password form forgets the code and back asks for a new one`() = runBlocking {
        var cancelled = 0
        var pairs = 0
        val c = controller { path, _ ->
            when {
                path == "/api/config" -> 200 to """{"backend":"materialious","internalAuth":true,"quickConnect":true}"""
                path == "/api/user/quickConnect/pair" -> { pairs++; 200 to """{"code":"AAAA000$pairs","expires":"${java.time.Instant.now().plusSeconds(300)}"}""" }
                path.endsWith("/credentials") -> 404 to ""
                path.startsWith("/api/user/quickConnect/") -> { cancelled++; 200 to "{}" }
                else -> 404 to ""
            }
        }
        c.connect("https://yt.example.org")
        c.until { it is AddState.Code }
        c.select(SignInMethod.Password)
        c.until { it is AddState.Password }
        c.select(SignInMethod.Code)
        assertEquals("AAAA0002", (c.until { it is AddState.Code && it.code == "AAAA0002" } as AddState.Code).code)
        assertTrue(cancelled >= 1)
    }

    private fun joinRoute(status: String, registered: Int = 200, credentials: () -> Pair<Int, String> = { 404 to "" }): (String, String) -> Pair<Int, String> = { path, _ ->
        when {
            path == "/api/config" -> 200 to """{"backend":"materialious","internalAuth":true,"quickConnect":true,"captchaDisabled":true}"""
            path == "/api/user/quickConnect/K7M2Q9XA" -> if (status.isEmpty()) 404 to "" else 200 to status
            path == "/api/user/quickConnect/K7M2Q9XA/receiver" -> registered to """{"success":true}"""
            path == "/api/user/quickConnect/K7M2Q9XA/credentials" -> credentials()
            path == "/api/user/me" -> 200 to """{"username":"alice"}"""
            path == "/api/user/quickConnect/pair" -> 200 to """{"code":"ZZZZ0000","expires":"${java.time.Instant.now().plusSeconds(300)}"}"""
            else -> 404 to ""
        }
    }

    @Test
    fun `a scanned code of a signed-in device is joined and the sign-in it sends opens the account`() = runBlocking {
        var receiver: String? = null
        val c = controller { path, body ->
            if (path.endsWith("/receiver")) receiver = Regex("\"publicKey\":\"([^\"]+)\"").find(body)!!.groupValues[1]
            joinRoute("""{"status":"pending"}""", credentials = {
                receiver?.let { key ->
                    val payload = """{"token":"sent-token","masterKey":"sent-master","username":"alice"}"""
                    200 to """{"cipher":"${SodiumBase64.encode(Sodium.sealBox(payload.toByteArray(), SodiumBase64.decode(key)))}"}"""
                } ?: (404 to "")
            })(path, body)
        }
        assertTrue(c.join("https://yt.example.org", "K7M2Q9XA"))
        val added = c.until { it is AddState.Added } as AddState.Added
        assertEquals("alice", added.profile.username)
        assertEquals("sent-token", registry.credentials(added.profile.id)?.token)
    }

    @Test
    fun `joining shows the waiting state until the other device sends`() = runBlocking {
        val c = controller(route = joinRoute("""{"status":"pending"}"""))
        assertTrue(c.join("https://yt.example.org", "K7M2Q9XA"))
        assertTrue(c.state.value is AddState.Joining)
    }

    @Test
    fun `a code that is gone, used or for a screen waiting on a sign-in is told apart`() = runBlocking {
        assertTrue(controller(route = joinRoute("")).also { it.join("https://yt.example.org", "K7M2Q9XA") }.state.value.let { it is AddState.Server && it.problem == AddProblem.CodeExpired })
        assertTrue(controller(route = joinRoute("""{"status":"completed"}""")).also { it.join("https://yt.example.org", "K7M2Q9XA") }.state.value.let { it is AddState.Server && it.problem == AddProblem.CodeExpired })
        assertTrue(controller(route = joinRoute("""{"status":"pending"}""", registered = 409)).also { it.join("https://yt.example.org", "K7M2Q9XA") }.state.value.let { it is AddState.Server && it.problem == AddProblem.CodeUsed })
        // A screen waiting for a sign-in has nothing to give this device: the sign-in screen opens and the link waits.
        val waiting = controller(route = joinRoute("""{"status":"awaiting"}""") )
        assertEquals(false, waiting.join("https://yt.example.org", "K7M2Q9XA"))
        assertTrue(waiting.until { it is AddState.Code } is AddState.Code)
    }

    @Test
    fun `no code is made while the app is in the background and one is made when it returns`() = runBlocking {
        var pairs = 0
        val probed = java.util.concurrent.CountDownLatch(1)
        val c = controller { path, _ ->
            when {
                path == "/api/config" -> { probed.countDown(); 200 to """{"backend":"materialious","internalAuth":true,"quickConnect":true}""" }
                path == "/api/user/quickConnect/pair" -> { pairs++; 200 to """{"code":"K7M2Q9XA","expires":"${java.time.Instant.now().plusSeconds(300)}"}""" }
                // The code is alive: a 404 here would make the controller replace it, and a second one would be counted.
                path == "/api/user/quickConnect/K7M2Q9XA" -> 200 to "{}"
                else -> 404 to ""
            }
        }
        c.visible(false)
        c.connect("https://yt.example.org")
        // The server has been probed, so the controller is past the point where it would mint; a slow runner only waits longer.
        assertTrue(probed.await(10, java.util.concurrent.TimeUnit.SECONDS))
        delay(200)
        assertEquals(0, pairs)
        c.visible(true)
        c.until { it is AddState.Code }
        assertEquals(1, pairs)
    }
}
