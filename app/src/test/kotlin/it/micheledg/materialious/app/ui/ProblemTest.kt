package it.micheledg.materialious.app.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import it.micheledg.materialious.app.design.PHONE
import it.micheledg.materialious.network.BackendException
import it.micheledg.materialious.ui.LocalSignInAgain
import it.micheledg.materialious.ui.Placeholder
import it.micheledg.materialious.ui.Problem
import it.micheledg.materialious.ui.ProblemKind
import it.micheledg.materialious.ui.problemOf
import it.micheledg.materialious.ui.shots.assertAccessible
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
class ProblemTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `a 5xx is a server problem, a refused session is a sign-in, a dropped connection is a network one`() {
        assertEquals(ProblemKind.Server, problemOf(BackendException("x", 503)))
        assertEquals(ProblemKind.Unauthorized, problemOf(BackendException("x", 401)))
        assertEquals(ProblemKind.Generic, problemOf(BackendException("x", 404)))
        assertEquals(ProblemKind.Network, problemOf(java.io.IOException("x")))
    }

    @Test fun `a network problem offers a retry and a server problem says so`() {
        var retried = 0
        compose.setContent { MaterialiousTheme(dynamic = false) { Problem(ProblemKind.Network, onRetry = { retried++ }) } }
        compose.onNodeWithText("Could not load. Check the connection.").assertExists()
        compose.onNodeWithText("Try again").performClick()
        assertEquals(1, retried)
        compose.assertAccessible()
    }

    @Test fun `a server problem has its own line`() {
        compose.setContent { MaterialiousTheme(dynamic = false) { Problem(ProblemKind.Server, onRetry = {}) } }
        compose.onNodeWithText("The server had a problem. Try again later.").assertExists()
    }

    @Test fun `an expired session offers to sign in again when the shell can`() {
        var signedIn = 0
        compose.setContent { MaterialiousTheme(dynamic = false) { CompositionLocalProvider(LocalSignInAgain provides { signedIn++ }) { Problem(ProblemKind.Unauthorized, onRetry = {}) } } }
        compose.onNodeWithText("Session expired.").assertExists()
        compose.onNodeWithText("Sign in").performClick()
        assertEquals(1, signedIn)
    }

    @Test fun `an empty screen is an icon and one line`() {
        compose.setContent { MaterialiousTheme(dynamic = false) { Placeholder("Nothing watched yet") } }
        compose.onNodeWithText("Nothing watched yet").assertExists()
    }
}
