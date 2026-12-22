package it.micheledg.materialious.app.ui

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import it.micheledg.materialious.app.data.AddState
import it.micheledg.materialious.app.data.PasswordProblem
import it.micheledg.materialious.app.data.SignInMethod
import it.micheledg.materialious.app.design.PHONE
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
class SignInScreenTest {
    @get:Rule val compose = createComposeRule()

    private val server = "https://yt.example.org"

    private fun screen(
        state: AddState,
        onMethod: (SignInMethod) -> Unit = {},
        onShare: (String) -> Unit = {},
        onSignIn: (String, CharArray) -> Unit = { _, _ -> },
        onTwoFactor: (String) -> Unit = {},
    ) = compose.setContent {
        MaterialiousTheme(dynamic = false) { SignInScreen(state, onMethod, {}, onShare, onSignIn, onTwoFactor) }
    }

    @Test
    fun `the code is one text node and the share action hands it over`() {
        var shared: String? = null
        screen(AddState.Code(server, "K7M2Q9XA", 0), onShare = { shared = it })
        compose.onNodeWithText("K7M2Q9XA").assertExists()
        compose.onNodeWithContentDescription("Share").performClick()
        assertEquals("K7M2Q9XA", shared)
    }

    @Test
    fun `a code that is still being made has no share action`() {
        screen(AddState.Code(server, "", 0))
        compose.onNodeWithContentDescription("Share").assertDoesNotExist()
    }

    @Test
    fun `the switch is shown only when the server offers both and reports the pick`() {
        var picked: SignInMethod? = null
        screen(AddState.Code(server, "K7M2Q9XA", 0, canUsePassword = true), onMethod = { picked = it })
        compose.onNodeWithText("Code").assertIsSelected()
        compose.onNodeWithText("Password").performClick()
        assertEquals(SignInMethod.Password, picked)
    }

    @Test
    fun `a server with one way has no switch`() {
        screen(AddState.Password(server, canUseCode = false))
        compose.onNodeWithText("Code").assertDoesNotExist()
    }

    @Test
    fun `sign in needs both fields and hands the password over as characters`() {
        var got: Pair<String, String>? = null
        screen(AddState.Password(server, canUseCode = false), onSignIn = { u, p -> got = u to String(p) })
        compose.onNodeWithText("Sign in").assertIsNotEnabled()
        compose.onNodeWithText("Username").performTextInput("alice")
        compose.onNodeWithText("Sign in").assertIsNotEnabled()
        compose.onNodeWithText("Password").performTextInput("hunter2")
        compose.onNodeWithText("Sign in").assertIsEnabled()
        compose.onNodeWithText("Sign in").performClick()
        assertEquals("alice" to "hunter2", got)
    }

    @Test
    fun `while the keys are derived the form is locked`() {
        screen(AddState.Password(server, busy = true, canUseCode = true))
        compose.onNodeWithContentDescription("Sign in").assertExists()
        compose.onNodeWithText("Username").assertIsNotEnabled()
    }

    @Test
    fun `a wrong password is said under the field`() {
        screen(AddState.Password(server, problem = PasswordProblem.Wrong))
        compose.onNodeWithText("Wrong username or password").assertExists()
    }

    @Test
    fun `the two factor code takes six digits only`() {
        var sent: String? = null
        screen(AddState.Password(server, needsTwoFactor = true), onTwoFactor = { sent = it })
        compose.onNodeWithText("Verify").assertIsNotEnabled()
        compose.onNodeWithText("Authentication code").performTextInput("123456")
        compose.onNodeWithText("Verify").assertIsEnabled()
        compose.onNodeWithText("Verify").performClick()
        assertEquals("123456", sent)
    }

    @Test
    fun `the code comes with its QR code and the time it has left`() {
        compose.setContent {
            MaterialiousTheme(dynamic = false) {
                SignInScreen(AddState.Code(server, "K7M2Q9XA", 247_000), {}, {}, {}, { _, _ -> }, {}, clock = { 0L })
            }
        }
        compose.onNodeWithText("K7M2Q9XA").assertExists()
        compose.onNodeWithContentDescription("QR code for signing in").assertExists()
        compose.onNodeWithText("4:07").assertExists()
        compose.onNodeWithContentDescription("Expires in 4:07").assertExists()
    }
}
