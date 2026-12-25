package it.micheledg.materialious.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import it.micheledg.materialious.network.BackendClient
import it.micheledg.materialious.network.CastMedia
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CastConnectingTest {
    private val cast = CastRemote(
        ApplicationProvider.getApplicationContext<Context>(), CoroutineScope(Dispatchers.Unconfined),
        CastMedia(BackendClient("http://localhost")),
    ) { "https://yt.example" }

    @Test fun `a device shows as connecting, and a session that does not start is said`() {
        cast.connecting("tv")
        assertEquals("tv", cast.ui.value.connectingId)
        cast.sessionFailed()
        assertNull(cast.ui.value.connectingId)
        assertEquals(CastFailure.Connect, cast.ui.value.failure)
        cast.connecting("tv")
        assertNull(cast.ui.value.failure)
    }

    @Test fun `a session nobody asked for fails quietly`() {
        cast.sessionFailed()
        assertNull(cast.ui.value.failure)
    }

    @Test fun `disconnecting or closing the sheet forgets the failure`() {
        cast.connecting("tv")
        cast.sessionFailed()
        cast.disconnect()
        assertNull(cast.ui.value.failure)
        cast.connecting("tv")
        cast.sessionFailed()
        cast.clearFailure()
        assertNull(cast.ui.value.failure)
    }
}
