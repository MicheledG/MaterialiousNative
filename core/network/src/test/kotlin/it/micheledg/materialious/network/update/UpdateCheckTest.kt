package it.micheledg.materialious.network.update

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckTest {
    private val base = "https://github.com/MicheledG/MaterialiousNative/releases"

    private fun release(
        tag: String = "android-v0.2.0",
        draft: Boolean = false,
        prerelease: Boolean = false,
        body: String = "## What is new\n- Faster feed\n- Fixes",
        assets: String = """[{"name":"MaterialiousNative-0.2.0.apk","browser_download_url":"$base/download/android-v0.2.0/MaterialiousNative-0.2.0.apk"}]""",
    ) = """{"tag_name":"$tag","draft":$draft,"prerelease":$prerelease,"html_url":"$base/tag/$tag","body":${if (body.isEmpty()) "null" else "\"${body.replace("\n", "\\n")}\""},"assets":$assets}"""

    @Test fun `the latest release gives its version, the apk and short notes`() {
        val latest = UpdateCheck.parse(release())!!
        assertEquals("0.2.0", latest.version)
        assertEquals("$base/download/android-v0.2.0/MaterialiousNative-0.2.0.apk", latest.downloadUrl)
        assertEquals("$base/tag/android-v0.2.0", latest.pageUrl)
        assertEquals("What is new Faster feed Fixes", latest.notes)
    }

    @Test fun `drafts, prereleases and other tags are ignored`() {
        assertNull(UpdateCheck.parse(release(draft = true)))
        assertNull(UpdateCheck.parse(release(prerelease = true)))
        assertNull(UpdateCheck.parse(release(tag = "v1.0.0")))
        assertNull(UpdateCheck.parse(release(tag = "android-v1.x")))
        assertNull(UpdateCheck.parse("not json"))
        assertNull(UpdateCheck.parse("[]"))
    }

    @Test fun `a release without an apk falls back to its page`() {
        val latest = UpdateCheck.parse(release(assets = "[]", body = ""))!!
        assertEquals(latest.pageUrl, latest.downloadUrl)
        assertEquals("", latest.notes)
    }

    @Test fun `an apk hosted elsewhere is never offered`() {
        val assets = """[{"name":"x.apk","browser_download_url":"https://evil.example/x.apk"}]"""
        val latest = UpdateCheck.parse(release(assets = assets))!!
        assertEquals(latest.pageUrl, latest.downloadUrl)
    }

    @Test fun `versions compare numerically per component`() {
        assertTrue(UpdateCheck.isNewer("0.10.0", "0.9.9"))
        assertTrue(UpdateCheck.isNewer("1.0", "0.9.9"))
        assertTrue(UpdateCheck.isNewer("0.1.1", "0.1"))
        assertFalse(UpdateCheck.isNewer("0.1.0", "0.1"))
        assertFalse(UpdateCheck.isNewer("0.2.0", "0.2.0"))
        assertFalse(UpdateCheck.isNewer("0.1.9", "0.2.0"))
        assertFalse(UpdateCheck.isNewer("garbage", "0.2.0"))
        assertFalse(UpdateCheck.isNewer("0.2.0", "0.0.0-debug"))
    }

    @Test fun `the automatic check runs once a day`() {
        val day = UpdateCheck.MIN_INTERVAL_MS
        assertTrue(UpdateCheck.isDue(1_000, null))
        assertFalse(UpdateCheck.isDue(day - 1, 0))
        assertTrue(UpdateCheck.isDue(day, 0))
        assertTrue(UpdateCheck.isDue(100, 5_000))
    }

    @Test fun `long notes are cut`() {
        val notes = UpdateCheck.shortNotes("x".repeat(500))
        assertEquals(160, notes.length)
        assertTrue(notes.endsWith("…"))
    }

    @Test fun `the client reads the answer and the status codes`() {
        MockWebServer().use { server ->
            val client = UpdateClient(url = server.url("/latest").toString())
            server.enqueue(MockResponse().setBody(release()))
            assertEquals("0.2.0", (client.fetch() as UpdateFetch.Found).latest.version)
            assertEquals("application/vnd.github+json", server.takeRequest().getHeader("Accept"))
            server.enqueue(MockResponse().setResponseCode(404))
            assertEquals(UpdateFetch.None, client.fetch())
            server.enqueue(MockResponse().setResponseCode(403))
            assertEquals(UpdateFetch.RateLimited, client.fetch())
            server.enqueue(MockResponse().setResponseCode(500))
            assertEquals(UpdateFetch.Failed, client.fetch())
        }
    }
}
