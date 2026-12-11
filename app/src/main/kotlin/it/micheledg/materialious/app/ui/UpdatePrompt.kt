package it.micheledg.materialious.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalUriHandler
import it.micheledg.materialious.app.UpdateController
import it.micheledg.materialious.settings.UpdateDialog
import it.micheledg.materialious.settings.UpdateStatus

/** The notice for a newer version found when the app opened; "Download" hands the APK address to the browser. */
@Composable
fun UpdatePrompt(updates: UpdateController) {
    val state by updates.state.collectAsState()
    val available = state.status as? UpdateStatus.Available
    val uriHandler = LocalUriHandler.current
    if (state.prompt && available != null) {
        UpdateDialog(
            available,
            onDownload = { updates.decline(); uriHandler.openUri(state.download) },
            onLater = updates::decline,
        )
    }
}
