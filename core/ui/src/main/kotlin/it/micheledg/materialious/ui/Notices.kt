package it.micheledg.materialious.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.withTimeoutOrNull

/** How long a notice stays, in milliseconds. */
const val NOTICE_MILLIS = 4_000L

/**
 * The one notice of the app, for every transient message (a skipped segment, a saved video, a copied text): up to two lines on the
 * inverse surface with at most one action, for [NOTICE_MILLIS]. A new one replaces the one showing, so there is never more than
 * one. True when the action was tapped.
 */
suspend fun SnackbarHostState.notice(message: String, action: String? = null): Boolean {
    currentSnackbarData?.dismiss()
    val result = withTimeoutOrNull(NOTICE_MILLIS) { showSnackbar(message, action, duration = SnackbarDuration.Indefinite) }
    return result == SnackbarResult.ActionPerformed
}

/**
 * Where [notice]s appear: the bottom start of the width it is given, [bottomInset] above the bottom edge. In a
 * box, align it to the bottom (`Modifier.align(Alignment.BottomCenter)`); it spans the width and keeps the notice at the start.
 */
@Composable
fun NoticeHost(state: SnackbarHostState, modifier: Modifier = Modifier, bottomInset: Dp = 0.dp) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.BottomStart) {
        SnackbarHost(state, Modifier.padding(bottom = bottomInset)) { data ->
            Snackbar(
                modifier = Modifier.padding(12.dp),
                action = data.visuals.actionLabel?.let { label ->
                    { TextButton(onClick = { data.performAction() }, colors = ButtonDefaults.textButtonColors(contentColor = SnackbarDefaults.actionColor)) { Text(label) } }
                },
            ) { Text(data.visuals.message, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
    }
}

/** The name of a SponsorBlock category as the settings rows show it ("Sponsor"), or [category] itself when it is not one the app lists. */
fun sponsorCategoryName(resources: android.content.res.Resources, category: String): String = when (category) {
    "sponsor" -> resources.getString(R.string.sb_category_sponsor)
    "selfpromo" -> resources.getString(R.string.sb_category_selfpromo)
    "interaction" -> resources.getString(R.string.sb_category_interaction)
    "intro" -> resources.getString(R.string.sb_category_intro)
    "outro" -> resources.getString(R.string.sb_category_outro)
    "preview" -> resources.getString(R.string.sb_category_preview)
    "filler" -> resources.getString(R.string.sb_category_filler)
    "music_offtopic" -> resources.getString(R.string.sb_category_music_offtopic)
    else -> category
}
