package it.micheledg.materialious.app.data

import it.micheledg.materialious.app.profiles.MemorySecrets
import it.micheledg.materialious.app.profiles.MemoryStorage
import it.micheledg.materialious.app.profiles.ProfileRegistry
import it.micheledg.materialious.network.AccountClient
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

    private fun controller(route: (path: String, body: String) -> Pair<Int, String>): AddProfileController {
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val buffer = okio.Buffer().also { b -> chain.request().body?.writeTo(b) }
            val (code, text) = route(chain.request().url.encodedPath, buffer.readUtf8())
            reply(chain, code, text)
        }.build()
        return AddProfileController(scope, registry, http, pollMillis = 20, client = { AccountClient(it, null, http) })
    }

    private suspend fun AddProfileController.until(check: (AddState) -> Boolean): AddState {
        withTimeout(10_000) { while (!check(state.value)) delay(10) }
        return state.value
    }

    @Test
    fun `a server that is not Materialious or has no quick connect is refused`() = runBlocking {
        var config = """{"backend":"invidious"}"""
        val c = controller { _, _ -> 200 to config }
        c.connect("https://other.example.org")
        assertEquals(AddProblem.NotMaterialious, (c.until { it is AddState.Server && it.problem != null } as AddState.Server).problem)
        config = """{"backend":"materialious","internalAuth":true,"quickConnect":false}"""
        c.connect("https://other.example.org")
        assertEquals(AddProblem.NoQuickConnect, (c.until { it is AddState.Server && it.problem == AddProblem.NoQuickConnect } as AddState.Server).problem)
        c.connect("not a url")
        assertEquals(AddProblem.BadAddress, (c.state.value as AddState.Server).problem)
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
}
