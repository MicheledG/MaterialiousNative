package it.micheledg.materialious.app.ui

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import it.micheledg.materialious.app.AppController
import it.micheledg.materialious.app.data.AppContainer
import it.micheledg.materialious.app.data.ProfileDatabase
import it.micheledg.materialious.app.profiles.MemorySecrets
import it.micheledg.materialious.app.profiles.MemoryStorage
import it.micheledg.materialious.app.profiles.ProfileRegistry
import it.micheledg.materialious.network.BackendClient
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h800dp-night")
class OverlayThemeTest {
    @get:Rule val rule = createComposeRule()

    @Test fun `what lies over the app takes its dark theme`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val container = AppContainer(ProfileRegistry(MemoryStorage(), MemorySecrets()), BackendClient.defaultHttpClient()) {
            Room.inMemoryDatabaseBuilder(context, ProfileDatabase::class.java).build()
        }
        val controller = AppController(container)
        var luminance = 1f
        rule.setContent { AppRoot(container, controller, overlay = { luminance = MaterialTheme.colorScheme.surface.luminance() }) }
        rule.waitForIdle()
        assertTrue("$luminance", luminance < 0.2f)
    }
}
