package gdn.stieglitz.lanistasync.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import gdn.stieglitz.lanistasync.R
import gdn.stieglitz.lanistasync.data.ServiceState
import gdn.stieglitz.lanistasync.data.SourceId
import gdn.stieglitz.lanistasync.data.SourceReport
import gdn.stieglitz.lanistasync.data.SyncOutcome
import gdn.stieglitz.lanistasync.sync.SourcePermissions
import gdn.stieglitz.lanistasync.ui.theme.spacing

/*
 * Everything about connecting services (Lanista, Technogym): login form, details and
 * disconnecting. Used by the guide, the settings and the overview.
 */

/** What the screens show about one service. */
data class ServiceUi(
    val state: ServiceState = ServiceState.NOT_CONNECTED,
    /** How the last sync went for it, null if it did not take part */
    val report: SourceReport? = null,
    val syncedAtMs: Long? = null,
    /** Health Connect data types of this service that are not allowed */
    val permissionsMissing: Boolean = false,
)

fun Map<SourceId, ServiceUi>.connected(): Set<SourceId> = filterValues { it.state == ServiceState.CONNECTED }.keys

@get:StringRes
val SourceId.nameRes: Int get() = when (this) {
    SourceId.LANISTA -> R.string.service_lanista
    SourceId.TECHNOGYM -> R.string.service_technogym
}

@get:StringRes
private val SourceId.dataRes: Int get() = when (this) {
    SourceId.LANISTA -> R.string.service_data_lanista
    SourceId.TECHNOGYM -> R.string.service_data_technogym
}

/** First letter of the service in a circle: the app has no right to use the logos. */
@Composable
fun ServiceBadge(source: SourceId, size: Dp, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val (bg, fg) = when (source) {
        SourceId.LANISTA -> scheme.primaryContainer to scheme.onPrimaryContainer
        SourceId.TECHNOGYM -> scheme.tertiaryContainer to scheme.onTertiaryContainer
    }
    Box(modifier.size(size).clip(CircleShape).background(bg).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
        Text(
            stringResource(source.nameRes).take(1),
            style = if (size > 64.dp) MaterialTheme.typography.displayMedium else MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold, color = fg,
        )
    }
}

/** One service in the settings. */
@Composable
fun ServiceRow(source: SourceId, ui: ServiceUi, onClick: () -> Unit) {
    val sub = when (ui.state) {
        ServiceState.NOT_CONNECTED -> stringResource(R.string.service_not_connected)
        ServiceState.LOGIN_NEEDED -> stringResource(R.string.service_login_needed)
        ServiceState.DISCONNECTING -> stringResource(R.string.service_disconnecting)
        ServiceState.CONNECTED -> when {
            ui.permissionsMissing -> stringResource(R.string.service_permissions_missing)
            ui.report == null || ui.syncedAtMs == null -> stringResource(R.string.service_connected)
            ui.report.outcome == SyncOutcome.SUCCESS -> stringResource(R.string.service_synced, Fmt.dateTime(ui.syncedAtMs))
            else -> stringResource(R.string.service_failed, Fmt.dateTime(ui.syncedAtMs))
        }
    }
    SettingsRow(
        icon = null,
        leading = { ServiceBadge(source, 40.dp) },
        title = stringResource(source.nameRes),
        sub = sub,
        trailing = when (ui.state) {
            ServiceState.CONNECTED, ServiceState.DISCONNECTING -> null
            ServiceState.LOGIN_NEEDED -> {
                { Pill(stringResource(R.string.service_action_needed), MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer) }
            }
            ServiceState.NOT_CONNECTED -> {
                { Pill(stringResource(R.string.connect), MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer) }
            }
        },
        enabled = ui.state != ServiceState.DISCONNECTING,
        onClick = onClick,
    )
}

/**
 * Opens the login of a service. With [askPermissions] it then asks for the Health Connect
 * permissions that are still missing and starts a sync; the guide does both on later pages.
 */
@Composable
fun rememberServiceLogin(vm: MainViewModel, askPermissions: Boolean): (SourceId) -> Unit {
    var open by rememberSaveable { mutableStateOf<SourceId?>(null) }
    val services by vm.services.collectAsStateWithLifecycle()
    val state by vm.loginState.collectAsStateWithLifecycle()
    val launcher = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) {
        vm.refreshHealth(thenSync = true)
    }
    open?.let { source ->
        val connected = services?.get(source)?.state == ServiceState.CONNECTED
        LaunchedEffect(connected) {
            if (!connected) return@LaunchedEffect
            open = null
            if (askPermissions) {
                val wanted = SourcePermissions.requested(services.orEmpty().connected())
                if (vm.needsPermissions(wanted)) launcher.launch(wanted) else vm.syncNow()
            }
        }
        LoginSheet(source, state, vm::login) { open = null; vm.cancelLogin() }
    }
    return { open = it }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LoginSheet(source: SourceId, state: LoginState, onLogin: OnLogin, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))) {
        LoginContent(source, state, onLogin)
    }
}

typealias OnLogin = (source: SourceId, email: String, password: String, studioId: Int?) -> Unit

@Composable
fun LoginContent(source: SourceId, state: LoginState, onLogin: OnLogin) {
    val spacing = MaterialTheme.spacing
    val scheme = MaterialTheme.colorScheme
    val name = stringResource(source.nameRes)
    val email = rememberTextFieldState()
    val password = rememberTextFieldState()
    val studio = rememberTextFieldState()
    var showStudio by rememberSaveable { mutableStateOf(false) }
    // Technogym cannot stay logged in without the password, so the user has to agree to keeping it
    val storesPassword = source == SourceId.TECHNOGYM
    var agreed by rememberSaveable { mutableStateOf(false) }

    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding()
            .padding(horizontal = spacing.xl).padding(bottom = spacing.xl),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ServiceBadge(source, 40.dp)
            Spacer(Modifier.width(spacing.lg))
            Text(stringResource(R.string.login_title, name), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        }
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
        if (source == SourceId.LANISTA) {
            if (showStudio) OutlinedTextField(
                state = studio,
                label = { Text(stringResource(R.string.studio_id)) },
                lineLimits = TextFieldLineLimits.SingleLine,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            ) else TextButton(onClick = { showStudio = true }) { Text(stringResource(R.string.studio_id_show)) }
        }
        if (storesPassword) SectionCard(color = scheme.surfaceContainerHigh) {
            SettingsRow(Icons.Filled.Lock, stringResource(R.string.keep_login), stringResource(R.string.keep_login_sub, name),
                checked = agreed) { agreed = !agreed }
        }
        (state as? LoginState.Error)?.let {
            Text(loginErrorText(it.error, source), color = scheme.error, style = MaterialTheme.typography.bodyMedium)
        }
        Button(
            onClick = {
                onLogin(source, email.text.toString(), password.text.toString(), studio.text.toString().toIntOrNull())
                password.clearText()
            },
            enabled = state !is LoginState.Running && email.text.isNotBlank() && password.text.isNotEmpty() && (agreed || !storesPassword),
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) {
            if (state is LoginState.Running) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            else Text(stringResource(R.string.connect))
        }
        Text(
            stringResource(if (storesPassword) R.string.login_privacy_stored else R.string.login_privacy, name),
            style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
        )
    }
}

class ServiceActions(
    val onLogin: (SourceId) -> Unit = {},
    val onPermissions: () -> Unit = {},
    val onDisconnect: (SourceId, deleteData: Boolean) -> Unit = { _, _ -> },
)

/** Details of a service that is or was connected. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServiceSheet(source: SourceId, ui: ServiceUi, actions: ServiceActions, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))) {
        ServiceDetail(source, ui, actions, onDismiss)
    }
}

@Composable
fun ServiceDetail(source: SourceId, ui: ServiceUi, actions: ServiceActions, onDismiss: () -> Unit) {
    val spacing = MaterialTheme.spacing
    val scheme = MaterialTheme.colorScheme
    val name = stringResource(source.nameRes)
    var confirm by rememberSaveable { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding()
            .padding(horizontal = spacing.xl).padding(bottom = spacing.xl),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ServiceBadge(source, 40.dp)
            Spacer(Modifier.width(spacing.lg))
            Text(name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        }
        if (ui.state == ServiceState.LOGIN_NEEDED) {
            Text(stringResource(R.string.service_login_needed_text, name), style = MaterialTheme.typography.bodyMedium)
            Button(onClick = { onDismiss(); actions.onLogin(source) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.login_again)) }
        }
        ui.report?.let { report ->
            SectionTitle(stringResource(R.string.last_sync))
            ui.syncedAtMs?.let { Text(Fmt.dateTime(it), style = MaterialTheme.typography.bodyMedium) }
            Text(sourceReportText(report), style = MaterialTheme.typography.bodyMedium,
                color = if (report.outcome == SyncOutcome.SUCCESS) scheme.onSurfaceVariant else scheme.error)
        }
        SectionTitle(stringResource(R.string.service_data_title))
        Text(stringResource(source.dataRes), style = MaterialTheme.typography.bodyMedium)
        AnimatedVisibility(ui.permissionsMissing && ui.state == ServiceState.CONNECTED) {
            Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                Text(stringResource(R.string.service_permissions_missing_text), style = MaterialTheme.typography.bodyMedium, color = scheme.error)
                FilledTonalButton(onClick = actions.onPermissions) { Text(stringResource(R.string.grant_permissions)) }
            }
        }
        TextButton(onClick = { confirm = true }) { Text(stringResource(R.string.disconnect), color = scheme.error) }
    }
    if (confirm) DisconnectDialog(name, onDismiss = { confirm = false }) { deleteData ->
        confirm = false
        onDismiss()
        actions.onDisconnect(source, deleteData)
    }
}

@Composable
private fun DisconnectDialog(name: String, onDismiss: () -> Unit, onConfirm: (deleteData: Boolean) -> Unit) {
    var deleteData by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.disconnect_title, name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.md)) {
                Text(stringResource(R.string.disconnect_text, name))
                Column(Modifier.selectableGroup()) {
                    listOf(false to R.string.disconnect_keep, true to R.string.disconnect_delete).forEach { (value, label) ->
                        Row(
                            Modifier.fillMaxWidth().selectable(selected = deleteData == value, role = Role.RadioButton) { deleteData = value }
                                .padding(vertical = MaterialTheme.spacing.md),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = deleteData == value, onClick = null)
                            Spacer(Modifier.width(MaterialTheme.spacing.md))
                            Text(stringResource(label), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(deleteData) }) { Text(stringResource(R.string.disconnect), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** On the overview: nothing is connected yet, or a service needs a new login. */
@Composable
fun ServicesCard(services: Map<SourceId, ServiceState>, onLogin: (SourceId) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val spacing = MaterialTheme.spacing
    val expired = services.filterValues { it == ServiceState.LOGIN_NEEDED }.keys
    Surface(shape = MaterialTheme.shapes.extraLarge, color = scheme.tertiaryContainer) {
        Column(Modifier.padding(spacing.xl).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.md)) {
            if (expired.isEmpty()) {
                Text(stringResource(R.string.connect_first), style = MaterialTheme.typography.titleLarge, color = scheme.onTertiaryContainer)
                Text(stringResource(R.string.no_service_text), color = scheme.onTertiaryContainer)
                services.filterValues { it == ServiceState.NOT_CONNECTED }.keys.forEach { source ->
                    Button(onClick = { onLogin(source) }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.connect_service, stringResource(source.nameRes)))
                    }
                }
            } else expired.forEach { source ->
                val name = stringResource(source.nameRes)
                Text(stringResource(R.string.service_login_needed_title, name), style = MaterialTheme.typography.titleLarge, color = scheme.onTertiaryContainer)
                Text(stringResource(R.string.service_login_needed_text, name), color = scheme.onTertiaryContainer)
                Button(onClick = { onLogin(source) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.login_again)) }
            }
        }
    }
}
