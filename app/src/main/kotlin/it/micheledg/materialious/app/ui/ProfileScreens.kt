package it.micheledg.materialious.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import it.micheledg.materialious.R
import it.micheledg.materialious.app.data.AddProblem
import it.micheledg.materialious.app.profiles.DEFAULT_SERVER
import it.micheledg.materialious.app.profiles.Profile

/** A profile's initial in a circle: the stock Surface and Text, there is no avatar component. */
@Composable
fun ProfileAvatar(profile: Profile, modifier: Modifier = Modifier, size: androidx.compose.ui.unit.Dp = 40.dp) {
    Surface(modifier.size(size), shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
        // The initial scales with the circle, not with the font size: a larger font must not push it out.
        val fontSize = with(androidx.compose.ui.platform.LocalDensity.current) { (size * 0.45f).toSp() }
        Box(contentAlignment = Alignment.Center) { Text(profile.initial, style = MaterialTheme.typography.titleMedium.copy(fontSize = fontSize, lineHeight = fontSize)) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfilePickerScreen(profiles: List<Profile>, onPick: (Profile) -> Unit, onAdd: () -> Unit) {
    Scaffold(topBar = { TopAppBar(title = { Text(stringResource(R.string.profiles)) }) }) { padding ->
        Centered(padding) {
            profiles.forEach { p ->
                OutlinedCard(onClick = { onPick(p) }, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    ListItem(
                        leadingContent = { ProfileAvatar(p) },
                        headlineContent = { Text(p.label) },
                        supportingContent = { Text(p.serverUrl.substringAfter("://")) },
                        trailingContent = if (p.hasPin) {
                            { Icon(Icons.Filled.Lock, contentDescription = stringResource(R.string.pin)) }
                        } else null,
                    )
                }
            }
            TextButton(onClick = onAdd, modifier = Modifier.padding(top = 8.dp)) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Text(stringResource(R.string.add_profile), modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}

/** The column of a form screen: centred and no wider than 600 dp on a big window. */
@Composable
private fun Centered(padding: androidx.compose.foundation.layout.PaddingValues, arrangement: Arrangement.Vertical = Arrangement.Top, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 600.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = arrangement, content = content)
    }
}

/** The PIN keypad is the system's: a numeric password field. [message] reports a wrong PIN or the wait. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PinScreen(profile: Profile, message: String?, onSubmit: (String) -> Unit, onCancel: () -> Unit) {
    var pin by rememberSaveable { mutableStateOf("") }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(profile.label) },
                navigationIcon = { IconButton(onClick = onCancel) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back)) } },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(24.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ProfileAvatar(profile, size = 72.dp)
            OutlinedTextField(
                value = pin,
                onValueChange = { v -> if (v.length <= 4 && v.all { it.isDigit() }) pin = v },
                label = { Text(stringResource(R.string.enter_pin)) },
                singleLine = true,
                isError = message != null,
                supportingText = message?.let { { Text(it) } },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                modifier = Modifier.widthIn(max = 280.dp).fillMaxWidth(),
            )
            Button(onClick = { onSubmit(pin); pin = "" }, enabled = pin.length == 4) { Text(stringResource(R.string.unlock)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddServerScreen(busy: Boolean, problem: AddProblem?, first: Boolean, onConnect: (String) -> Unit, onCancel: () -> Unit, initial: String = DEFAULT_SERVER) {
    var address by rememberSaveable { mutableStateOf(initial) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.add_profile)) },
                navigationIcon = {
                    if (!first) IconButton(onClick = onCancel) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back)) }
                },
            )
        },
    ) { padding ->
        Centered(padding, Arrangement.spacedBy(16.dp)) {
            OutlinedTextField(
                value = address,
                onValueChange = { address = it },
                label = { Text(stringResource(R.string.server)) },
                singleLine = true,
                isError = problem != null,
                supportingText = problem?.let { { Text(stringResource(it.message())) } },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(onClick = { onConnect(address) }, enabled = !busy && address.isNotBlank()) {
                if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text(stringResource(R.string.connect))
            }
        }
    }
}

private fun AddProblem.message(): Int = when (this) {
    AddProblem.BadAddress -> R.string.problem_bad_address
    AddProblem.Unreachable -> R.string.problem_unreachable
    AddProblem.NotMaterialious -> R.string.problem_not_materialious
    AddProblem.NoQuickConnect -> R.string.problem_no_quick_connect
    AddProblem.Network -> R.string.problem_network
}

/** The Quick Connect code this device shows; a signed-in device approves it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickConnectCodeScreen(server: String, code: String, onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(server.substringAfter("://")) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back)) } },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(24.dp).fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            if (code.isEmpty()) CircularProgressIndicator()
            else Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // Two groups of four: the code is read aloud and typed in halves.
                code.chunked(4).forEach { half ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        half.forEach { ch ->
                            OutlinedCard { Text(ch.toString(), modifier = Modifier.widthIn(min = 40.dp).padding(horizontal = 8.dp, vertical = 12.dp), style = MaterialTheme.typography.headlineMedium, fontFamily = FontFamily.Monospace, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
                        }
                    }
                }
            }
            Text(stringResource(R.string.sign_in_code_hint), style = MaterialTheme.typography.bodyMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            if (code.isNotEmpty()) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
        }
    }
}
