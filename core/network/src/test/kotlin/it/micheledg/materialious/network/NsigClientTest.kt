package it.micheledg.materialious.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class NsigClientTest {
    private fun withServer(block: (MockWebServer, BackendClient) -> Unit) {
        MockWebServer().use { server ->
            server.start()
            block(server, BackendClient(server.url("/").toString(), sessionToken = "SESSION"))
        }
    }

    @Test
    fun `posts the player id and the values with the session bearer`() = withServer { server, backend ->
        server.enqueue(MockResponse().setBody("""{"solved":{"abc":"cba_x","d-e":"e-d_x"},"signatureTimestamp":20794}"""))
        val result = backend.nsig("98ec7f09", listOf("abc", "d-e"))
        val request = server.takeRequest()
        assertEquals("/api/nsig", request.path)
        assertEquals("Bearer SESSION", request.getHeader("Authorization"))
        val body = Json.parseToJsonElement(request.body.readUtf8()).jsonObject
        assertEquals("98ec7f09", body.getValue("playerId").jsonPrimitive.content)
        assertEquals(listOf("abc", "d-e"), body.getValue("n").jsonArray.map { it.jsonPrimitive.content })
        assertEquals(mapOf("abc" to "cba_x", "d-e" to "e-d_x"), result.solved)
        assertEquals(20794, result.signatureTimestamp)
    }

    @Test
    fun `a proxied address gives its target back`() {
        val backend = BackendClient("https://tube.example/", sessionToken = "SESSION")
        val target = "https://manifest.example/a b/index.m3u8?x=1+2&y=%2F"
        assertEquals(target, backend.proxyTarget(backend.proxyUrl(target)))
        assertEquals("https://other.example/x%2Fy", backend.proxyTarget("https://other.example/x%2Fy"))
    }

    @Test
    fun `an empty list asks for the timestamp only`() = withServer { server, backend ->
        server.enqueue(MockResponse().setBody("""{"solved":{},"signatureTimestamp":null}"""))
        val result = backend.nsig("98ec7f09", emptyList())
        assertTrue(result.solved.isEmpty())
        assertNull(result.signatureTimestamp)
    }

    @Test
    fun `a refusal carries the status`() = withServer { server, backend ->
        server.enqueue(MockResponse().setResponseCode(401))
        try {
            backend.nsig("98ec7f09", listOf("abc"))
            fail("expected a BackendException")
        } catch (e: BackendException) {
            assertEquals(401, e.code)
        }
    }
}
