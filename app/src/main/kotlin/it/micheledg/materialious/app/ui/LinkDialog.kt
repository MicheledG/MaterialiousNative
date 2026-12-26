package it.micheledg.materialious.app.ui

import it.micheledg.materialious.ui.OutOfPictureInPicture
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import it.micheledg.materialious.R
import it.micheledg.materialious.network.LinkKind
import it.micheledg.materialious.network.QrLink

/**
 * The one question a scanned code asks, as the web client's `/link` page does: the code to compare with the screen that
 * shows it and, for a sign-in, the one thing it means (the other device gets full access until it is signed out).
 */
@Composable
fun LinkConfirmDialog(kind: LinkKind, code: String, busy: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    OutOfPictureInPicture {
        AlertDialog(
            onDismissRequest = { if (!busy) onDismiss() },
            title = { Text(stringResource(if (kind == LinkKind.SignIn) R.string.link_sign_in_title else R.string.link_remote_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(QrLink.format(code), Modifier.testTag("link-code"), style = MaterialTheme.typography.headlineSmall.copy(fontFamily = FontFamily.Monospace))
                    if (kind == LinkKind.SignIn) Text(stringResource(R.string.link_sign_in_body))
                }
            },
            confirmButton = {
                TextButton(onClick = onConfirm, enabled = !busy, modifier = Modifier.testTag("link-confirm")) {
                    Text(stringResource(if (kind == LinkKind.SignIn) R.string.link_confirm_sign_in else R.string.link_confirm_link))
                }
            },
            dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
