package it.micheledg.materialious.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW

@Composable
fun MainScreen(state: UiState, model: MainViewModel) {
    Scaffold(modifier = Modifier.fillMaxSize()) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!state.signedIn) SignIn(state, model) else Player(state, model)
            state.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
private fun SignIn(state: UiState, model: MainViewModel) {
    var password by remember { mutableStateOf("") }
    OutlinedTextField(
        value = state.backendUrl,
        onValueChange = model::setBackendUrl,
        label = { Text("Server") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = state.username,
        onValueChange = model::setUsername,
        label = { Text("Username") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = password,
        onValueChange = { password = it },
        label = { Text("Password") },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth(),
    )
    Button(
        onClick = {
            model.signIn(password.toCharArray())
            password = ""
        },
        enabled = !state.busy && state.backendUrl.isNotBlank() && state.username.isNotBlank() && password.isNotEmpty(),
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Sign in") }
    if (state.busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
}

@Composable
private fun Player(state: UiState, model: MainViewModel) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = state.videoId,
            onValueChange = model::setVideoId,
            label = { Text("Video ID") },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        Button(onClick = model::play, enabled = !state.busy && state.videoId.isNotBlank()) { Text("Play") }
    }
    if (state.busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    PlayerSurface(
        player = model.player,
        surfaceType = SURFACE_TYPE_SURFACE_VIEW,
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f),
    )
    state.title?.let { Text(it, style = MaterialTheme.typography.titleMedium) }

    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    val duration = state.durationMs.coerceAtLeast(1)
    Slider(
        value = if (dragging) dragValue else (state.positionMs.toFloat() / duration).coerceIn(0f, 1f),
        onValueChange = {
            dragging = true
            dragValue = it
        },
        onValueChangeFinished = {
            dragging = false
            model.seekTo((dragValue * duration).toLong())
        },
        enabled = state.durationMs > 0,
    )
    Text(
        "${clock(state.positionMs)} / ${clock(state.durationMs)}   buffered ${clock(state.bufferedMs)}   ${state.playerState}",
        style = MaterialTheme.typography.bodyMedium,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = model::togglePlay, enabled = state.durationMs > 0) { Text(if (state.isPlaying) "Pause" else "Resume") }
        OutlinedButton(onClick = { model.seekTo((state.positionMs - 10_000).coerceAtLeast(0)) }, enabled = state.durationMs > 0) { Text("-10 s") }
        OutlinedButton(onClick = { model.seekTo((state.positionMs + 30_000).coerceAtMost(state.durationMs)) }, enabled = state.durationMs > 0) { Text("+30 s") }
    }
    if (state.heights.size > 1) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            state.heights.forEach { h ->
                FilterChip(selected = state.height == h, onClick = { model.selectHeight(h) }, label = { Text("${h}p") })
            }
        }
    }
    OutlinedButton(onClick = model::signOut) { Text("Sign out") }
}

private fun clock(ms: Long): String {
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}
