package it.micheledg.materialious.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import it.micheledg.materialious.player.ui.PlayerScreen

@Composable
fun MainScreen(state: UiState, model: MainViewModel) {
    val playing = state.playing
    if (playing != null) {
        PlayerScreen(
            videoId = playing,
            environment = remember(playing) { model.environment() },
            onBack = model::closePlayer,
            modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface),
        )
        return
    }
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
        Button(onClick = model::play, enabled = state.videoId.isNotBlank()) { Text("Play") }
    }
    OutlinedButton(onClick = model::signOut) { Text("Sign out") }
}
