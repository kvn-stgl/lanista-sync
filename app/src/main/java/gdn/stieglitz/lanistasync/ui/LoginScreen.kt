package gdn.stieglitz.lanistasync.ui

import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import gdn.stieglitz.lanistasync.ui.theme.Brand
import gdn.stieglitz.lanistasync.R
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun LoginScreen(vm: MainViewModel) {
    val state by vm.loginState.collectAsStateWithLifecycle()
    LoginContent(state, vm::login)
}

@Composable
fun LoginContent(state: LoginState, onLogin: (email: String, password: String, studioId: Int?) -> Unit) {
    val email = rememberTextFieldState()
    val password = rememberTextFieldState()
    val bu = rememberTextFieldState()
    var showBu by rememberSaveable { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme

    Column(Modifier.fillMaxSize().background(scheme.surface).verticalScroll(rememberScrollState()).imePadding()) {
        Box(
            // Brand gradient in both themes, so the white text always has enough contrast
            Modifier.fillMaxWidth().heightIn(min = 260.dp)
                .background(Brush.linearGradient(listOf(Brand.Teal, Brand.TealDeep))),
            contentAlignment = Alignment.BottomStart,
        ) {
            Column(Modifier.statusBarsPadding().padding(24.dp)) {
                // Icon foreground (ring fills, dumbbell pops in); its content sits in the inner
                // two thirds, hence the size and the offset that aligns it with the text
                AnimatedIllustration(R.drawable.avd_splash, Modifier.size(96.dp).offset(x = (-20).dp, y = 8.dp), aspectRatio = 1f)
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.displaySmall, color = Color.White)
                Text(stringResource(R.string.login_tagline), style = MaterialTheme.typography.titleMedium,
                    color = Color.White.copy(alpha = 0.9f))
            }
        }

        ElevatedCard(Modifier.padding(16.dp).fillMaxWidth()) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AnimatedIllustration(R.drawable.avd_connect, Modifier.fillMaxWidth(0.6f).align(Alignment.CenterHorizontally), loop = true)
                Text(stringResource(R.string.login_title), style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    state = email,
                    label = { Text(stringResource(R.string.email)) },
                    lineLimits = TextFieldLineLimits.SingleLine,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedSecureTextField(
                    state = password,
                    label = { Text(stringResource(R.string.password)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (showBu) {
                    OutlinedTextField(
                        state = bu,
                        label = { Text(stringResource(R.string.studio_id)) },
                        lineLimits = TextFieldLineLimits.SingleLine,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    TextButton(onClick = { showBu = true }) { Text(stringResource(R.string.studio_id_show)) }
                }
                (state as? LoginState.Error)?.let {
                    Text(errorText(it.error), color = scheme.error, style = MaterialTheme.typography.bodyMedium)
                }
                Button(
                    onClick = {
                        onLogin(email.text.toString(), password.text.toString(), bu.text.toString().toIntOrNull())
                        password.clearText()
                    },
                    enabled = state !is LoginState.Running && email.text.isNotBlank() && password.text.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {
                    if (state is LoginState.Running) CircularProgressIndicator(Modifier.size(22.dp), color = scheme.onPrimary, strokeWidth = 2.dp)
                    else Text(stringResource(R.string.login))
                }
            }
        }

        Column(Modifier.padding(horizontal = 28.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.Lock, null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
            Text(
                stringResource(R.string.login_privacy),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}
