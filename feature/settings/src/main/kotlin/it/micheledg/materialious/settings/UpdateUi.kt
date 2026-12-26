package it.micheledg.materialious.settings

import it.micheledg.materialious.ui.OutOfPictureInPicture
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.testTag

/** What the last look at the project's releases found. */
sealed interface UpdateStatus {
    data object Idle : UpdateStatus
    data object Checking : UpdateStatus
    data object UpToDate : UpdateStatus
    data object Failed : UpdateStatus
    data class Available(val version: String, val notes: String) : UpdateStatus
}

/** The update check as About shows it: the state, "Check for updates", and "Download" (opens the APK in the browser). */
data class UpdateActions(
    val status: UpdateStatus = UpdateStatus.Idle,
    val onCheck: () -> Unit = {},
    val onDownload: () -> Unit = {},
)

/** The notice shown when the check on opening the app finds a newer version. */
@Composable
fun UpdateDialog(available: UpdateStatus.Available, onDownload: () -> Unit, onLater: () -> Unit) {
    OutOfPictureInPicture {
        AlertDialog(
            onDismissRequest = onLater,
            title = { Text(stringResource(R.string.update_title)) },
            text = {
                Text(
                    buildString {
                        append(stringResource(R.string.update_available, available.version))
                        if (available.notes.isNotBlank()) append("\n\n").append(available.notes)
                    },
                )
            },
            confirmButton = { TextButton(onClick = onDownload, modifier = androidx.compose.ui.Modifier.testTag("update-download")) { Text(stringResource(R.string.update_download)) } },
            dismissButton = { TextButton(onClick = onLater, modifier = androidx.compose.ui.Modifier.testTag("update-later")) { Text(stringResource(R.string.update_later)) } },
        )
    }
}
