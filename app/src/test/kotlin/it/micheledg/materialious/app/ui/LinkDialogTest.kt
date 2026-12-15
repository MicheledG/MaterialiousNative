package it.micheledg.materialious.app.ui

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import it.micheledg.materialious.app.design.PHONE
import it.micheledg.materialious.network.LinkKind
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = PHONE)
class LinkDialogTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `a sign-in shows the code in two groups and the one thing it means`() {
        var confirmed = 0
        compose.setContent { MaterialiousTheme(dynamic = false) { LinkConfirmDialog(LinkKind.SignIn, "K7M2Q9XA", false, { confirmed++ }, {}) } }
        compose.onNodeWithText("Sign in the other device?").assertExists()
        compose.onNodeWithTag("link-code").assertExists()
        compose.onNodeWithText("K7M2-Q9XA").assertExists()
        compose.onNodeWithText("It gets full access to your account until you sign it out.").assertExists()
        compose.onNodeWithTag("link-confirm").performClick()
        assertEquals(1, confirmed)
    }

    @Test
    fun `linking a phone to a TV has no consequence line and cancel dismisses`() {
        var dismissed = 0
        compose.setContent { MaterialiousTheme(dynamic = false) { LinkConfirmDialog(LinkKind.Remote, "0123ABCD", false, {}, { dismissed++ }) } }
        compose.onNodeWithText("Link this device to the TV?").assertExists()
        compose.onNodeWithText("0123-ABCD").assertExists()
        compose.onNodeWithText("It gets full access to your account until you sign it out.").assertDoesNotExist()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(1, dismissed)
    }

    @Test
    fun `while it sends neither button can be pressed twice`() {
        compose.setContent { MaterialiousTheme(dynamic = false) { LinkConfirmDialog(LinkKind.SignIn, "K7M2Q9XA", true, {}, {}) } }
        compose.onNodeWithTag("link-confirm").assertIsNotEnabled()
        compose.onNodeWithText("Cancel").assertIsNotEnabled()
    }
}
