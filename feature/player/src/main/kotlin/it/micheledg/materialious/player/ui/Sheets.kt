package it.micheledg.materialious.player.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import it.micheledg.materialious.player.R
import androidx.compose.ui.unit.dp
import it.micheledg.materialious.player.PlayerUiState
import it.micheledg.materialious.player.captions.CaptionTrackInfo
import it.micheledg.materialious.player.chapters.Chapters

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChapterSheet(chapters: Chapters, positionMs: Long, onSelect: (Long) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) { ChapterSheetContent(chapters, positionMs, onSelect) }
}

@Composable
fun ChapterSheetContent(chapters: Chapters, positionMs: Long, onSelect: (Long) -> Unit) {
    val current = chapters.indexAt(positionMs)
    val listState = rememberLazyListState()
    LaunchedEffect(Unit) { if (current > 0) listState.scrollToItem(current) }
    LazyColumn(state = listState) {
        itemsIndexed(chapters.list) { index, chapter ->
            ListItem(
                headlineContent = { Text(chapter.title, maxLines = 2) },
                supportingContent = { Text(formatClock(chapter.startMs)) },
                colors = if (index == current) {
                    ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                } else {
                    ListItemDefaults.colors()
                },
                modifier = Modifier.clickable { onSelect(chapter.startMs) },
            )
        }
    }
}

private enum class SettingsPage { MAIN, QUALITY, SPEED, CAPTIONS }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    state: PlayerUiState,
    speed: Float,
    onQuality: (Int?) -> Unit,
    onSpeed: (Float) -> Unit,
    onCaptionsOff: () -> Unit,
    onCaptionTrack: (CaptionTrackInfo) -> Unit,
    onDismiss: () -> Unit,
    onShareAtTime: (() -> Unit)? = null,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        SettingsSheetContent(state, speed, onQuality, onSpeed, onCaptionsOff, onCaptionTrack, onDismiss, onShareAtTime = onShareAtTime)
    }
}

@Composable
fun SettingsSheetContent(
    state: PlayerUiState,
    speed: Float,
    onQuality: (Int?) -> Unit,
    onSpeed: (Float) -> Unit,
    onCaptionsOff: () -> Unit,
    onCaptionTrack: (CaptionTrackInfo) -> Unit,
    onDismiss: () -> Unit,
    initialPage: Int = 0,
    onShareAtTime: (() -> Unit)? = null,
) {
    var page by remember { mutableStateOf(SettingsPage.entries[initialPage]) }
    run {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            if (page != SettingsPage.MAIN) {
                ListItem(
                    headlineContent = {
                        Text(
                            when (page) {
                                SettingsPage.QUALITY -> stringResource(R.string.quality)
                                SettingsPage.SPEED -> stringResource(R.string.playback_speed)
                                else -> stringResource(R.string.captions)
                            },
                            style = MaterialTheme.typography.titleMedium,
                        )
                    },
                    leadingContent = {
                        IconButton(onClick = { page = SettingsPage.MAIN }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back)) }
                    },
                )
            }
            when (page) {
                SettingsPage.MAIN -> {
                    if (state.heights.isNotEmpty()) {
                        ListItem(
                            headlineContent = { Text(stringResource(R.string.quality)) },
                            supportingContent = {
                                Text(if (state.selectedHeight == null) "Auto (${state.playingHeight ?: "-"}p)" else "${state.selectedHeight}p")
                            },
                            leadingContent = { Icon(Icons.Filled.HighQuality, contentDescription = null) },
                            modifier = Modifier.clickable { page = SettingsPage.QUALITY },
                        )
                    }
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.playback_speed)) },
                        supportingContent = { Text(formatSpeed(speed)) },
                        leadingContent = { Icon(Icons.Filled.Speed, contentDescription = null) },
                        modifier = Modifier.clickable { page = SettingsPage.SPEED },
                    )
                    if (state.captionTracks.isNotEmpty()) {
                        ListItem(
                            headlineContent = { Text(stringResource(R.string.captions)) },
                            supportingContent = { Text(state.activeCaption?.let(::captionLabel) ?: stringResource(R.string.off)) },
                            leadingContent = { Icon(Icons.Filled.ClosedCaption, contentDescription = null) },
                            modifier = Modifier.clickable { page = SettingsPage.CAPTIONS },
                        )
                    }
                    onShareAtTime?.let { share ->
                        ListItem(
                            headlineContent = { Text(stringResource(R.string.share_at_time)) },
                            leadingContent = { Icon(Icons.Filled.Share, contentDescription = null) },
                            modifier = Modifier.clickable { onDismiss(); share() },
                        )
                    }
                }
                SettingsPage.QUALITY -> {
                    RadioRow(stringResource(R.string.auto), state.selectedHeight == null) { onQuality(null); onDismiss() }
                    for (h in state.heights) RadioRow("${h}p", state.selectedHeight == h) { onQuality(h); onDismiss() }
                }
                SettingsPage.SPEED -> for (s in SPEEDS) RadioRow(formatSpeed(s), s == speed) { onSpeed(s); onDismiss() }
                SettingsPage.CAPTIONS -> {
                    RadioRow(stringResource(R.string.off), !state.captionsOn) { onCaptionsOff(); onDismiss() }
                    for (t in captionTracksSorted(state)) RadioRow(captionLabel(t), state.captionsOn && state.activeCaption?.baseUrl == t.baseUrl) {
                        onCaptionTrack(t)
                        onDismiss()
                    }
                }
            }
        }
    }
}

/** The language of the active or the first track first, uploaded before automatic, then the rest by name. */
internal fun captionTracksSorted(state: PlayerUiState): List<CaptionTrackInfo> {
    val lead = (state.activeCaption ?: state.captionTracks.firstOrNull { !it.isAuto })?.languageCode
    return state.captionTracks.sortedWith(
        compareBy<CaptionTrackInfo> { it.languageCode != lead }.thenBy { it.isAuto }.thenBy { it.name },
    )
}

internal fun captionLabel(t: CaptionTrackInfo): String =
    buildString {
        append(t.name.ifBlank { t.languageCode })
        if (t.translatedTo != null) append(" (translated)") else if (t.isAuto && !t.name.contains("auto", true)) append(" (auto-generated)")
    }

@Composable
private fun RadioRow(label: String, selected: Boolean, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(label) },
        leadingContent = { RadioButton(selected = selected, onClick = null) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}
