package it.micheledg.materialious.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import it.micheledg.materialious.R
import it.micheledg.materialious.app.data.PairFailure
import it.micheledg.materialious.app.data.RemoteController
import it.micheledg.materialious.app.data.RemoteLink
import it.micheledg.materialious.network.RemoteCommand
import it.micheledg.materialious.network.RemoteQueueItem
import it.micheledg.materialious.network.RemoteState
import kotlinx.coroutines.delay

private val SPEEDS = listOf(0.5, 0.75, 1.0, 1.25, 1.5, 2.0)

/** m:ss or h:mm:ss. */
fun remoteClock(seconds: Double): String {
    val total = seconds.coerceAtLeast(0.0).toInt()
    val h = total / 3600
    val m = total % 3600 / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/**
 * The remote: the TVs to pick (or a code to link one), then what the picked TV plays with its controls.
 * [watching] is the video open on the phone, offered to the TV.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemoteSheet(remote: RemoteController, watching: RemoteQueueItem?, onDismiss: () -> Unit) {
    val ui by remote.ui.collectAsState()
    LaunchedEffect(Unit) { remote.refresh() }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val selected = ui.selected
            if (selected == null) {
                Text(stringResource(R.string.remote_title), style = MaterialTheme.typography.titleLarge)
                if (ui.receivers.isEmpty() && ui.loaded) Text(stringResource(R.string.remote_none), style = MaterialTheme.typography.bodyMedium)
                LazyColumn {
                    itemsIndexed(ui.receivers, key = { _, r -> r.id }) { _, r ->
                        ListItem(
                            modifier = Modifier.fillMaxWidth().clickable { remote.select(r) },
                            leadingContent = { Icon(Icons.Filled.Tv, null) },
                            headlineContent = { Text(r.name) },
                            supportingContent = r.nowPlayingTitle?.let { { Text(it, maxLines = 1) } },
                        )
                    }
                }
                LinkWithCode(ui.pairFailed, remote::pair)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Tv, null)
                    Text(selected.name, Modifier.weight(1f).padding(start = 12.dp), style = MaterialTheme.typography.titleLarge, maxLines = 1)
                    TextButton(onClick = remote::disconnect) { Text(stringResource(R.string.remote_disconnect)) }
                }
                when (ui.link) {
                    RemoteLink.Connecting -> Text(stringResource(R.string.remote_connecting))
                    RemoteLink.Offline, RemoteLink.Off -> Text(stringResource(R.string.remote_offline), color = MaterialTheme.colorScheme.error)
                    RemoteLink.Live -> Unit
                }
                if (watching != null && ui.state.videoId != watching.videoId) {
                    Button(onClick = { remote.send(RemoteCommand.Load(watching.videoId)) }, Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.remote_play_here))
                    }
                }
                RemoteControls(ui.state, ui.stateAt, remote::send)
            }
        }
    }
}

@Composable
private fun LinkWithCode(failure: PairFailure?, onLink: (String) -> Unit) {
    var code by remember { mutableStateOf("") }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = code, onValueChange = { code = it.uppercase().take(12) }, singleLine = true,
            label = { Text(stringResource(R.string.remote_link_code)) }, modifier = Modifier.weight(1f),
            isError = failure != null,
            supportingText = failure?.let {
                { Text(stringResource(when (it) { PairFailure.NotValid -> R.string.remote_code_invalid; PairFailure.Limited -> R.string.remote_code_limited; PairFailure.Network -> R.string.remote_code_network })) }
            },
        )
        Button(onClick = { onLink(code) }, enabled = code.length >= 4) { Text(stringResource(R.string.remote_link)) }
    }
}

@Composable
fun RemoteControls(state: RemoteState, stateAt: Long, send: (RemoteCommand) -> Unit) {
    if (state.videoId == null) { Text(stringResource(R.string.remote_idle)); return }
    // The position moves between reports; a drag holds it still until released.
    var clockNow by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state, stateAt) { while (true) { clockNow = System.currentTimeMillis(); delay(500) } }
    var dragging by remember { mutableStateOf<Float?>(null) }
    val position = dragging ?: state.positionAfter(clockNow - stateAt).toFloat()
    Text(state.title, style = MaterialTheme.typography.titleMedium, maxLines = 2)
    Text(state.author, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
    if (!state.live && state.duration > 0) {
        Slider(
            value = position.coerceIn(0f, state.duration.toFloat()), valueRange = 0f..state.duration.toFloat(),
            onValueChange = { dragging = it },
            onValueChangeFinished = { dragging?.let { send(RemoteCommand.Seek(it.toDouble())) }; dragging = null },
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(remoteClock(position.toDouble()), style = MaterialTheme.typography.labelMedium)
            Text(remoteClock(state.duration), style = MaterialTheme.typography.labelMedium)
        }
    }
    val playing = state.status == "playing" || state.status == "buffering"
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { send(RemoteCommand.Previous) }) { Icon(Icons.Filled.SkipPrevious, stringResource(R.string.remote_previous)) }
        IconButton(onClick = { send(RemoteCommand.SeekBy(-10.0)) }) { Icon(Icons.Filled.Replay10, stringResource(R.string.remote_back_10)) }
        FilledIconButton(onClick = { send(if (playing) RemoteCommand.Pause else RemoteCommand.Play) }) {
            Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, stringResource(if (playing) R.string.remote_pause else R.string.remote_play))
        }
        IconButton(onClick = { send(RemoteCommand.SeekBy(10.0)) }) { Icon(Icons.Filled.Forward10, stringResource(R.string.remote_forward_10)) }
        IconButton(onClick = { send(RemoteCommand.Next) }) { Icon(Icons.Filled.SkipNext, stringResource(R.string.remote_next)) }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { send(RemoteCommand.Mute(!state.muted)) }) {
            Icon(if (state.muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp, stringResource(if (state.muted) R.string.remote_unmute else R.string.remote_mute))
        }
        var volume by remember(state.volume) { mutableStateOf(state.volume.toFloat()) }
        Slider(value = volume, onValueChange = { volume = it }, onValueChangeFinished = { send(RemoteCommand.Volume(volume.toDouble())) }, modifier = Modifier.weight(1f))
        IconButton(onClick = { send(RemoteCommand.Stop) }) { Icon(Icons.Filled.Stop, stringResource(R.string.remote_stop)) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.captionTracks.isNotEmpty()) {
            var open by remember { mutableStateOf(false) }
            val active = state.captionTracks.firstOrNull { it.id == state.activeCaption }?.label ?: stringResource(R.string.remote_captions_off)
            TextButton(onClick = { open = true }) { Text(stringResource(R.string.remote_captions) + ": " + active) }
            DropdownMenu(open, { open = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.remote_captions_off)) }, onClick = { open = false; send(RemoteCommand.Captions(null)) })
                state.captionTracks.forEach { t -> DropdownMenuItem(text = { Text(t.label) }, onClick = { open = false; send(RemoteCommand.Captions(t.id)) }) }
            }
        }
        var speedOpen by remember { mutableStateOf(false) }
        TextButton(onClick = { speedOpen = true }) { Text(stringResource(R.string.remote_speed) + ": " + "%sx".format(state.speed.toString().removeSuffix(".0"))) }
        DropdownMenu(speedOpen, { speedOpen = false }) {
            SPEEDS.forEach { r -> DropdownMenuItem(text = { Text("%sx".format(r.toString().removeSuffix(".0"))) }, onClick = { speedOpen = false; send(RemoteCommand.Speed(r)) }) }
        }
    }
    if (state.queue.isNotEmpty()) {
        Text(stringResource(R.string.remote_queue), style = MaterialTheme.typography.titleSmall)
        state.queue.take(8).forEachIndexed { index, item ->
            ListItem(
                modifier = Modifier.clickable { send(RemoteCommand.QueuePlay(index)) },
                headlineContent = { Text(item.title ?: item.videoId, maxLines = 1) },
                trailingContent = { IconButton(onClick = { send(RemoteCommand.QueueRemove(index)) }) { Icon(Icons.Filled.Close, stringResource(R.string.remote_queue_remove)) } },
            )
        }
    }
}
