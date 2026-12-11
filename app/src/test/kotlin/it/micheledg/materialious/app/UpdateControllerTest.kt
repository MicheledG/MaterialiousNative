package it.micheledg.materialious.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import it.micheledg.materialious.network.update.UpdateClient
import it.micheledg.materialious.settings.UpdateStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UpdateControllerTest {
    private val server = MockWebServer()
    private var clock = 1_000_000_000L
    private val prefs = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("updates-test", Context.MODE_PRIVATE)

    @Before fun setUp() { prefs.edit().clear().commit() }
    @After fun tearDown() = server.shutdown()

    private val apk = "https://github.com/MicheledG/MaterialiousNative/releases/download/android-v0.2.0/MaterialiousNative-0.2.0.apk"

    private fun release(tag: String = "android-v0.2.0") =
        """{"tag_name":"$tag","draft":false,"prerelease":false,"html_url":"https://github.com/MicheledG/MaterialiousNative/releases/tag/$tag","body":"Faster feed","assets":[{"browser_download_url":"$apk"}]}"""

    private fun controller(installed: String) =
        UpdateController(prefs, installed, UpdateClient(url = server.url("/latest").toString()), { clock }, Dispatchers.Unconfined)

    @Test fun `opening the app with a newer release prompts once and never again after later`() = runBlocking {
        server.enqueue(MockResponse().setBody(release()))
        val c = controller("0.1.0")
        c.checkIfDue()
        val s = c.state.value
        assertEquals(UpdateStatus.Available("0.2.0", "Faster feed"), s.status)
        assertEquals(apk, s.download)
        assertTrue(s.prompt)
        c.decline()
        assertFalse(c.state.value.prompt)
        // A day later the same version is not offered again by the automatic check; the button still shows it.
        clock += 25 * 60 * 60 * 1000
        server.enqueue(MockResponse().setBody(release()))
        c.checkIfDue()
        assertFalse(c.state.value.prompt)
        assertTrue(c.state.value.status is UpdateStatus.Available)
    }

    @Test fun `the automatic check runs at most once a day`() = runBlocking {
        server.enqueue(MockResponse().setBody(release()))
        val c = controller("0.2.0")
        c.checkIfDue()
        c.checkIfDue()
        assertEquals(1, server.requestCount)
        assertEquals(UpdateStatus.UpToDate, c.state.value.status)
    }

    @Test fun `the button always looks and reports a failure, the automatic check stays quiet`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(500))
        val c = controller("0.1.0")
        c.checkIfDue()
        assertEquals(UpdateStatus.Idle, c.state.value.status)
        server.enqueue(MockResponse().setResponseCode(500))
        c.check()
        assertEquals(UpdateStatus.Failed, c.state.value.status)
        server.enqueue(MockResponse().setBody(release("android-v0.1.0")))
        c.check()
        assertEquals(UpdateStatus.UpToDate, c.state.value.status)
        assertFalse(c.state.value.prompt)
    }
}
