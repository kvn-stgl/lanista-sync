package gdn.stieglitz.lanistasync.ui

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import gdn.stieglitz.lanistasync.R
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import android.os.Build
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import gdn.stieglitz.lanistasync.data.Appearance
import gdn.stieglitz.lanistasync.data.ThemeMode
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Refresh
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import gdn.stieglitz.lanistasync.sync.Mapper
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import gdn.stieglitz.lanistasync.sync.HealthConnectGateway

@Composable
fun SettingsScreen(vm: MainViewModel) {
    val ctx = LocalContext.current
    val windowDays by vm.windowDays.collectAsStateWithLifecycle()
    val debugMode by vm.debugMode.collectAsStateWithLifecycle()
    val availability by vm.availability.collectAsStateWithLifecycle()
    val permissionsOk by vm.permissionsOk.collectAsStateWithLifecycle()
    val running by vm.syncRunning.collectAsStateWithLifecycle()
    var confirmRewrite by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshHealth() }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionTitle(stringResource(R.string.section_period))
        SectionCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.period_hint),
                    style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(7, 30, 90, 365).forEach { d ->
                        FilterChip(selected = windowDays == d, onClick = { vm.setWindow(d) },
                            label = { Text(daysText(d)) })
                    }
                }
                Text(stringResource(R.string.older_days_untouched),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        SectionTitle("Health Connect")
        SectionCard {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                CardListItem(
                    content = { Text(stringResource(R.string.hc_status)) },
                    supportingContent = {
                        Text(stringResource(when {
                            availability != HealthConnectGateway.Availability.AVAILABLE -> R.string.hc_status_unavailable
                            permissionsOk -> R.string.hc_status_ready
                            else -> R.string.hc_status_missing
                        }))
                    },
                )
                if (availability == HealthConnectGateway.Availability.AVAILABLE) {
                    ClickableRow(stringResource(R.string.open_hc), stringResource(R.string.open_hc_sub), Icons.Filled.Favorite) {
                        ctx.startActivity(Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS))
                    }
                }
                ClickableRow(stringResource(R.string.rewrite), stringResource(R.string.rewrite_sub), Icons.Filled.Refresh) {
                    confirmRewrite = true
                }
            }
        }

        SectionTitle(stringResource(R.string.section_calories))
        CaloriesCard(vm)

        SectionTitle(stringResource(R.string.section_account))
        SectionCard {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                ClickableRow(stringResource(R.string.logout_row), stringResource(R.string.logout_sub),
                    Icons.AutoMirrored.Filled.ExitToApp) { confirmLogout = true }
            }
        }

        SectionTitle(stringResource(R.string.section_appearance))
        AppearanceCard(vm)

        SectionTitle(stringResource(R.string.section_developer))
        SectionCard {
            CardListItem(
                content = { Text(stringResource(R.string.dev_mode)) },
                supportingContent = { Text(stringResource(R.string.dev_mode_sub)) },
                trailingContent = { Switch(checked = debugMode, onCheckedChange = vm::setDebugMode) },
            )
        }

        SectionTitle(stringResource(R.string.section_about))
        Text(
            stringResource(R.string.about_text, stringResource(R.string.app_name)),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp).fillMaxWidth())
    }

    if (confirmRewrite) AlertDialog(
        onDismissRequest = { confirmRewrite = false },
        title = { Text(stringResource(R.string.rewrite_confirm_title)) },
        text = { Text(stringResource(R.string.rewrite_confirm_text, daysText(windowDays))) },
        confirmButton = { TextButton(enabled = !running, onClick = { vm.syncNow(force = true); confirmRewrite = false }) { Text(stringResource(R.string.rewrite_confirm)) } },
        dismissButton = { TextButton(onClick = { confirmRewrite = false }) { Text(stringResource(R.string.cancel)) } },
    )
    if (confirmLogout) AlertDialog(
        onDismissRequest = { confirmLogout = false },
        title = { Text(stringResource(R.string.logout_title)) },
        text = { Text(stringResource(R.string.logout_text)) },
        confirmButton = { TextButton(onClick = { vm.logout(); confirmLogout = false }) { Text(stringResource(R.string.logout)) } },
        dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun CaloriesCard(vm: MainViewModel) {
    val ctx = LocalContext.current
    val enabled by vm.estimateCalories.collectAsStateWithLifecycle()
    val granted by vm.calorieGranted.collectAsStateWithLifecycle()
    val weight by vm.weight.collectAsStateWithLifecycle()
    val cached by vm.cachedWeight.collectAsStateWithLifecycle()
    val availability by vm.availability.collectAsStateWithLifecycle()
    val launcher = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { result ->
        vm.refreshHealth()
        if (result.containsAll(HealthConnectGateway.CALORIE_PERMISSIONS)) vm.setEstimateCalories(true)
    }
    fun requestPermissions() {
        val extra = if (vm.backgroundReadSupported()) setOf(HealthConnectGateway.BACKGROUND_READ) else emptySet()
        launcher.launch(HealthConnectGateway.CALORIE_PERMISSIONS + extra)
    }

    SectionCard {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
            CardListItem(
                content = { Text(stringResource(R.string.estimate_calories)) },
                supportingContent = { Text(stringResource(R.string.estimate_calories_sub)) },
                trailingContent = {
                    Switch(
                        checked = enabled,
                        enabled = availability == HealthConnectGateway.Availability.AVAILABLE,
                        onCheckedChange = { on ->
                            if (!on) vm.setEstimateCalories(false)
                            else if (granted) vm.setEstimateCalories(true)
                            else requestPermissions()
                        },
                    )
                },
            )
            AnimatedVisibility(enabled) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.weight_from_hc_title), style = MaterialTheme.typography.titleSmall)
                    when {
                        !granted -> {
                            Text(stringResource(R.string.weight_permission_missing), color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium)
                            TextButton(onClick = ::requestPermissions) { Text(stringResource(R.string.grant_permission)) }
                        }
                        else -> when (val w = weight) {
                            WeightState.Unknown, WeightState.Loading -> Text(stringResource(R.string.reading), style = MaterialTheme.typography.bodyMedium)
                            WeightState.None -> Text(
                                stringResource(R.string.weight_none_hint),
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
                            )
                            is WeightState.Error -> Text(stringResource(R.string.weight_read_failed, errorText(w.error)),
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                            is WeightState.Found -> {
                                Text("${Fmt.num(w.reading.kg)} kg", style = MaterialTheme.typography.headlineSmall)
                                KeyValue(stringResource(R.string.measured), Fmt.dateTime(w.reading.measuredAtMs))
                                KeyValue(stringResource(R.string.source), sourceLabel(ctx, w.reading.source, stringResource(R.string.source_self, stringResource(R.string.app_name))))
                            }
                        }
                    }
                    if (granted && weight !is WeightState.Found && cached != null) {
                        Text(stringResource(R.string.last_used, Fmt.num(cached!!.kg), Fmt.dateTime(cached!!.readAtMs)),
                            style = MaterialTheme.typography.bodySmall)
                    }
                    if (granted) TextButton(onClick = { vm.refreshWeight() }) { Text(stringResource(R.string.reread_weight)) }
                    Text(
                        stringResource(R.string.calorie_formula_hint, Fmt.num(Mapper.MET_STRENGTH), Fmt.num(Mapper.MET_ENDURANCE),
                            (Mapper.MAX_COUNTED_REST_SECONDS / 60).toInt().let { pluralStringResource(R.plurals.minutes_count, it, it) }),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        stringResource(R.string.double_count_hint),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary,
                    )
                }
            }
        }
    }
}

/** App label for a package, else the package name (Android does not always expose other packages). */
private fun sourceLabel(ctx: android.content.Context, pkg: String, self: String): String {
    if (pkg == ctx.packageName) return self
    return runCatching {
        val pm = ctx.packageManager
        "${pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0))} ($pkg)"
    }.getOrDefault(pkg)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppearanceCard(vm: MainViewModel) {
    val appearance = vm.appearance.collectAsStateWithLifecycle().value ?: Appearance()
    SectionCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.theme_mode), style = MaterialTheme.typography.bodyMedium)
            val modes = listOf(
                ThemeMode.SYSTEM to R.string.theme_system,
                ThemeMode.LIGHT to R.string.theme_light,
                ThemeMode.DARK to R.string.theme_dark,
            )
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                modes.forEachIndexed { i, (mode, label) ->
                    SegmentedButton(
                        selected = appearance.mode == mode,
                        onClick = { vm.setThemeMode(mode) },
                        shape = SegmentedButtonDefaults.itemShape(i, modes.size),
                    ) { Text(stringResource(label)) }
                }
            }
        }
        // Wallpaper colours exist from Android 12
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            CardListItem(
                content = { Text(stringResource(R.string.dynamic_color)) },
                supportingContent = { Text(stringResource(R.string.dynamic_color_sub, stringResource(R.string.app_name))) },
                trailingContent = { Switch(checked = appearance.dynamicColor, onCheckedChange = vm::setDynamicColor) },
            )
        }
    }
}
