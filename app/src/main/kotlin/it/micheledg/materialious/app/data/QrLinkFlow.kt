package it.micheledg.materialious.app.data

import it.micheledg.materialious.network.AccountClient
import it.micheledg.materialious.network.LinkKind
import it.micheledg.materialious.network.LinkTarget
import it.micheledg.materialious.network.QuickConnectPhase
import it.micheledg.materialious.network.QuickConnectSend
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What to do with a scanned code once the server has been asked about it. */
enum class LinkCheck { Confirm, Expired, AlreadySignedIn, Failed }

/** How a confirmed link ended. */
enum class LinkResult { Done, Expired, SendFailed, NotValid, Limited, Network }

/**
 * The signed-in half of a scanned `/link` code, as the web client's `/link` page does it: ask the server what the code
 * is, wait for the person's yes ([check] says whether to ask), then send this device's sign-in to the screen that shows
 * the code ([LinkKind.SignIn]) or link this phone to the TV that shows it ([LinkKind.Remote]). Nothing here logs the code.
 */
class QrLinkFlow(
    private val account: AccountClient,
    /** The account's master key in the web client's base64, which goes to the other device with its new session. */
    private val masterKey: String,
    private val remote: RemoteController,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    suspend fun check(target: LinkTarget): LinkCheck {
        // A TV's code is only known to the relay, which counts every miss against the caller: the person confirms first.
        if (target.kind == LinkKind.Remote) return LinkCheck.Confirm
        val status = try {
            withContext(io) { account.quickConnectStatus(target.code) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            return LinkCheck.Failed
        }
        return when {
            status == null || status.phase == QuickConnectPhase.Completed -> LinkCheck.Expired
            // Only a screen waiting for a sign-in (its key is registered) can be sent one.
            status.receiverPublicKey == null -> LinkCheck.AlreadySignedIn
            else -> LinkCheck.Confirm
        }
    }

    suspend fun confirm(target: LinkTarget): LinkResult = when (target.kind) {
        LinkKind.SignIn -> try {
            when (withContext(io) { account.sendQuickConnect(target.code, masterKey) }) {
                QuickConnectSend.Sent -> LinkResult.Done
                QuickConnectSend.Unknown -> LinkResult.Expired
                QuickConnectSend.Failed -> LinkResult.SendFailed
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            LinkResult.SendFailed
        }
        LinkKind.Remote -> when (remote.pairNow(target.code)) {
            null -> LinkResult.Done
            PairFailure.NotValid -> LinkResult.NotValid
            PairFailure.Limited -> LinkResult.Limited
            PairFailure.Network -> LinkResult.Network
        }
    }
}
