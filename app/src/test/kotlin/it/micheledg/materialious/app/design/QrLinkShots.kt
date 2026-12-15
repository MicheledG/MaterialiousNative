package it.micheledg.materialious.app.design

import androidx.compose.ui.test.junit4.createComposeRule
import it.micheledg.materialious.app.data.AddState
import it.micheledg.materialious.app.ui.JoiningScreen
import it.micheledg.materialious.app.ui.LinkConfirmDialog
import it.micheledg.materialious.app.ui.SignInScreen
import it.micheledg.materialious.network.LinkKind
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val SERVER = "https://yt.miro.micheledg.it"

/** The QR code screen, the question a scanned code asks and the wait for the other device; the subclasses give it a phone and a tablet. */
abstract class QrLinkShots(private val device: String) {
    @get:Rule val compose = createComposeRule()

    // The clock stands still at zero, so 247 seconds left reads 4:07 in every render.
    @Test fun signInCode() = compose.designShot(device, "link", "signin-code") {
        SignInScreen(AddState.Code(SERVER, "K7M2Q9XA", 247_000, canUsePassword = true), {}, {}, {}, { _, _ -> }, {}, clock = { 0L })
    }
    @Test fun confirmSignIn() = compose.designShot(device, "link", "confirm-signin", screen = true) { LinkConfirmDialog(LinkKind.SignIn, "K7M2Q9XA", false, {}, {}) }
    @Test fun confirmRemote() = compose.designShot(device, "link", "confirm-remote", screen = true) { LinkConfirmDialog(LinkKind.Remote, "0123ABCD", false, {}, {}) }
    @Test fun joining() = compose.designShot(device, "link", "joining") { JoiningScreen(SERVER, {}) }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = PHONE)
class QrLinkPhoneShots : QrLinkShots("phone")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = TABLET)
class QrLinkTabletShots : QrLinkShots("tablet")
