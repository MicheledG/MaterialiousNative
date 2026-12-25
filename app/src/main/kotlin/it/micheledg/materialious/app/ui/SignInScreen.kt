package it.micheledg.materialious.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.micheledg.materialious.R
import it.micheledg.materialious.app.data.AddState
import it.micheledg.materialious.app.data.PasswordProblem
import it.micheledg.materialious.app.data.SignInMethod
import it.micheledg.materialious.network.LinkKind
import it.micheledg.materialious.network.QrLink
import it.micheledg.materialious.ui.CodeWithQr

/**
 * Signing in to a server: a Code / Password switch (only when the server offers both) over either
 * the Quick Connect code this device shows or the password form. [state] is one of
 * [AddState.Code] and [AddState.Password].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SignInScreen(
    state: AddState,
    onMethod: (SignInMethod) -> Unit,
    onBack: () -> Unit,
    onShare: (String) -> Unit,
    onSignIn: (String, CharArray) -> Unit,
    onTwoFactor: (String) -> Unit,
    clock: () -> Long = System::currentTimeMillis,
) {
    val server = when (state) {
        is AddState.Code -> state.server
        is AddState.Password -> state.server
        else -> return
    }
    val method = if (state is AddState.Code) SignInMethod.Code else SignInMethod.Password
    val canSwitch = when (state) {
        is AddState.Code -> state.canUsePassword
        is AddState.Password -> state.canUseCode
        else -> false
    }
    val code = (state as? AddState.Code)?.code.orEmpty()
    // Held here: the password form leaves the screen while the code is shown.
    var username by rememberSaveable { mutableStateOf("") }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(server.substringAfter("://"), maxLines = 1) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back)) } },
                actions = {
                    if (method == SignInMethod.Code && code.isNotEmpty()) {
                        IconButton(onClick = { onShare(code) }) { Icon(Icons.Filled.Share, contentDescription = stringResource(R.string.share)) }
                    }
                },
            )
        },
    ) { padding ->
        Centered(padding, Arrangement.spacedBy(24.dp)) {
            if (canSwitch) MethodSwitch(method, onMethod, enabled = (state as? AddState.Password)?.busy != true)
            when (state) {
                is AddState.Code -> CodePanel(state.code, QrLink.build(server, LinkKind.SignIn, state.code), state.expiresAtMillis, clock)
                is AddState.Password -> PasswordPanel(state, username, { username = it }, onSignIn, onTwoFactor)
                else -> Unit
            }
        }
    }
}

@Composable
private fun MethodSwitch(method: SignInMethod, onMethod: (SignInMethod) -> Unit, enabled: Boolean) {
    val options = listOf(SignInMethod.Code to R.string.sign_in_code, SignInMethod.Password to R.string.sign_in_password)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, (m, label) ->
            SegmentedButton(
                selected = m == method,
                onClick = { onMethod(m) },
                enabled = enabled,
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
            ) { Text(stringResource(label), maxLines = 1) }
        }
    }
}

/** The code on one line in a monospace face (the text shrinks to fit, it never wraps), its QR code and the time it has left. */
@Composable
private fun CodePanel(code: String, url: String, expiresAtMillis: Long, clock: () -> Long) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(24.dp)) {
        if (code.isEmpty()) CircularProgressIndicator()
        else CodeWithQr(code, url, expiresAtMillis, Modifier.padding(vertical = 8.dp), clock)
    }
}

/** A signed-in device's code was joined: nothing to do here until that device sends the sign-in. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JoiningScreen(server: String, onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(server.substringAfter("://"), maxLines = 1) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back)) } },
            )
        },
    ) { padding ->
        Centered(padding, Arrangement.spacedBy(24.dp)) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(24.dp)) {
                CircularProgressIndicator()
                Text(stringResource(R.string.link_waiting), textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun PasswordPanel(state: AddState.Password, username: String, onUsername: (String) -> Unit, onSignIn: (String, CharArray) -> Unit, onTwoFactor: (String) -> Unit) {
    if (state.needsTwoFactor) TwoFactorForm(state, onTwoFactor) else PasswordForm(state, username, onUsername, onSignIn)
}

@Composable
private fun PasswordForm(state: AddState.Password, username: String, onUsername: (String) -> Unit, onSignIn: (String, CharArray) -> Unit) {
    var password by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    val problem = state.problem
    fun submit() {
        if (state.busy || username.isBlank() || password.isEmpty()) return
        val chars = password.toCharArray()
        password = ""
        onSignIn(username, chars)
    }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        OutlinedTextField(
            value = username,
            onValueChange = onUsername,
            label = { Text(stringResource(R.string.username)) },
            singleLine = true,
            enabled = !state.busy,
            isError = problem == PasswordProblem.Wrong,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.Username },
        )
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text(stringResource(R.string.password)) },
            singleLine = true,
            enabled = !state.busy,
            isError = problem != null,
            supportingText = problem?.let { { Text(stringResource(it.message())) } },
            visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { visible = !visible }) {
                    Icon(
                        if (visible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = stringResource(if (visible) R.string.hide_password else R.string.show_password),
                    )
                }
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { submit() }),
            modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.Password },
        )
        Button(onClick = ::submit, enabled = !state.busy && username.isNotBlank() && password.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
            SubmitLabel(state.busy, R.string.sign_in)
        }
    }
}

@Composable
private fun TwoFactorForm(state: AddState.Password, onTwoFactor: (String) -> Unit) {
    var token by rememberSaveable { mutableStateOf("") }
    val problem = state.problem
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        OutlinedTextField(
            value = token,
            onValueChange = { v -> if (v.length <= 6 && v.all { it.isDigit() }) token = v },
            label = { Text(stringResource(R.string.two_factor_code)) },
            singleLine = true,
            enabled = !state.busy,
            isError = problem != null,
            supportingText = problem?.let { { Text(stringResource(it.message())) } },
            textStyle = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Monospace),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { if (token.length == 6) onTwoFactor(token) }),
            modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.SmsOtpCode },
        )
        Button(onClick = { onTwoFactor(token); token = "" }, enabled = !state.busy && token.length == 6, modifier = Modifier.fillMaxWidth()) {
            SubmitLabel(state.busy, R.string.verify)
        }
    }
}

/** The button's words, or its progress while the derivation and the request run. */
@Composable
private fun SubmitLabel(busy: Boolean, label: Int) {
    val name = stringResource(label)
    if (busy) CircularProgressIndicator(Modifier.size(18.dp).semantics { contentDescription = name }, strokeWidth = 2.dp) else Text(name)
}

private fun PasswordProblem.message(): Int = when (this) {
    PasswordProblem.Wrong -> R.string.problem_wrong_password
    PasswordProblem.WrongCode -> R.string.problem_wrong_code
    PasswordProblem.Captcha -> R.string.problem_captcha
    PasswordProblem.Network -> R.string.problem_sign_in_network
}
