package it.micheledg.materialious.search

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import it.micheledg.materialious.data.DataServices
import it.micheledg.materialious.data.DataSettings
import it.micheledg.materialious.data.FakeInvidiousApi
import it.micheledg.materialious.ui.VideoActions
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h800dp-xxhdpi")
class SearchRestoreTest {
    @get:Rule val rule = createComposeRule()

    @Test fun `the words, the search and its filters survive a killed process`() {
        val services = DataServices(FakeInvidiousApi(), null, DataSettings(), "https://yt.example")
        val restoration = StateRestorationTester(rule)
        restoration.setContent {
            // A new store after the restore, as in a new process.
            val owner = remember { object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() } }
            CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                SearchRoute(services, SearchActions(VideoActions({}, {}, {}), {}))
            }
        }
        rule.onNode(hasSetTextAction()).performTextInput("blender")
        rule.onNode(hasSetTextAction()).performImeAction()
        rule.onNodeWithText("Filters").performClick()
        rule.onNodeWithText("Today").performClick()

        restoration.emulateSavedInstanceStateRestore()

        rule.onNode(hasSetTextAction()).assertTextContains("blender")
        rule.onNodeWithText("1 filter", substring = true).assertIsDisplayed()
    }
}
