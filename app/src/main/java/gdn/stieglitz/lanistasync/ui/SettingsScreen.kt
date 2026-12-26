package gdn.stieglitz.lanistasync.ui

import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import gdn.stieglitz.lanistasync.R
import gdn.stieglitz.lanistasync.data.Appearance
import gdn.stieglitz.lanistasync.data.ServiceState
import gdn.stieglitz.lanistasync.data.SourceId
import gdn.stieglitz.lanistasync.data.ThemeMode
import gdn.stieglitz.lanistasync.data.WeightReading
import gdn.stieglitz.lanistasync.sync.HealthConnectGateway
import gdn.stieglitz.lanistasync.sync.Mapper
import gdn.stieglitz.lanistasync.sync.SourcePermissions
import gdn.stieglitz.lanistasync.ui.theme.spacing

/** Everything the settings show, so they can be rendered without a ViewModel. */
data class SettingsUi(
    val services: Map<SourceId, ServiceUi>,
    val windowDays: Int,
    val availability: HealthConnectGateway.Availability,
    val permissionsOk: Boolean,
    val running: Boolean,
    val appearance: Appearance,
    val debugMode: Boolean,
    val calories: CaloriesUi,
    val versionName: String,
    /** Wallpaper colours exist from Android 12 */
    val dynamicColorSupported: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
)

data class CaloriesUi(
    val enabled: Boolean,
    val granted: Boolean,
    val weight: WeightState,
    val cached: WeightReading?,
)

class SettingsActions(
    val onWindow: (Int) -> Unit = {},
    val onRewrite: () -> Unit = {},
    val onPreview: () -> Unit = {},
    val onOpenHealthConnect: () -> Unit = {},
    val onGrantPermissions: () -> Unit = {},
    val onCalories: (Boolean) -> Unit = {},
    val onCaloriePermissions: () -> Unit = {},
    val onRefreshWeight: () -> Unit = {},
    val onThemeMode: (ThemeMode) -> Unit = {},
    val onDynamicColor: (Boolean) -> Unit = {},
    val onDebugMode: (Boolean) -> Unit = {},
    val service: ServiceActions = ServiceActions(),
)

/** Taps on the version that switch on developer mode, as on Android itself. */
private const val DEV_TAPS = 7

@Composable
fun SettingsScreen(vm: MainViewModel) {
    val ctx = LocalContext.current
    val windowDays by vm.windowDays.collectAsStateWithLifecycle()
    val debugMode by vm.debugMode.collectAsStateWithLifecycle()
    val availability by vm.availability.collectAsStateWithLifecycle()
    val permissionsOk by vm.permissionsOk.collectAsStateWithLifecycle()
    val running by vm.syncRunning.collectAsStateWithLifecycle()
    val appearance = vm.appearance.collectAsStateWithLifecycle().value ?: Appearance()
    val caloriesOn by vm.estimateCalories.collectAsStateWithLifecycle()
    val calorieGranted by vm.calorieGranted.collectAsStateWithLifecycle()
    val weight by vm.weight.collectAsStateWithLifecycle()
    val cached by vm.cachedWeight.collectAsStateWithLifecycle()
    val services = vm.services.collectAsStateWithLifecycle().value.orEmpty()
    val login = rememberServiceLogin(vm, askPermissions = true)
    var showPreview by rememberSaveable { mutableStateOf(false) }
    if (showPreview) PreviewSheet(vm) { showPreview = false }
    val disconnectFailed by vm.disconnectFailed.collectAsStateWithLifecycle()
    disconnectFailed?.let {
        AlertDialog(
            onDismissRequest = vm::disconnectFailedSeen,
            title = { Text(stringResource(R.string.disconnect_failed_title)) },
            text = { Text(stringResource(R.string.disconnect_failed_text, stringResource(it.nameRes))) },
            confirmButton = { TextButton(onClick = vm::disconnectFailedSeen) { Text(stringResource(R.string.close)) } },
        )
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshHealth() }

    val permissions = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { vm.refreshHealth(thenSync = true) }
    val caloriePermissions = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { result ->
        vm.refreshHealth()
        if (result.containsAll(HealthConnectGateway.CALORIE_PERMISSIONS)) vm.setEstimateCalories(true)
    }
    fun requestCaloriePermissions() {
        val extra = if (vm.backgroundReadSupported()) setOf(HealthConnectGateway.BACKGROUND_READ) else emptySet()
        caloriePermissions.launch(HealthConnectGateway.CALORIE_PERMISSIONS + extra)
    }
    val version = remember(ctx) {
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull().orEmpty()
    }

    SettingsContent(
        SettingsUi(
            services, windowDays, availability, permissionsOk, running, appearance, debugMode,
            CaloriesUi(caloriesOn, calorieGranted, weight, cached), version,
        ),
        SettingsActions(
            onWindow = vm::setWindow,
            onRewrite = { vm.syncNow(force = true) },
            onOpenHealthConnect = { ctx.startActivity(Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS)) },
            onGrantPermissions = { permissions.launch(SourcePermissions.requested(services.connected())) },
            onCalories = { on ->
                when {
                    !on -> vm.setEstimateCalories(false)
                    calorieGranted -> vm.setEstimateCalories(true)
                    else -> requestCaloriePermissions()
                }
            },
            onCaloriePermissions = ::requestCaloriePermissions,
            onRefreshWeight = { vm.refreshWeight() },
            onThemeMode = vm::setThemeMode,
            onDynamicColor = vm::setDynamicColor,
            onDebugMode = vm::setDebugMode,
            onPreview = { showPreview = true },
            service = ServiceActions(
                onLogin = login,
                onPermissions = { permissions.launch(SourcePermissions.requested(services.connected())) },
                onDisconnect = { source, deleteData -> vm.disconnect(source, deleteData) },
            ),
        ),
    )
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SettingsContent(ui: SettingsUi, actions: SettingsActions, modifier: Modifier = Modifier) {
    val spacing = MaterialTheme.spacing
    val uriHandler = LocalUriHandler.current
    val ctx = LocalContext.current
    val noBrowser = stringResource(R.string.no_browser)
    // Without a browser (or with one blocked by a work profile) openUri throws; say so instead of crashing
    val openLink: (String) -> Unit = remember(uriHandler, ctx, noBrowser) {
        { url ->
            runCatching { uriHandler.openUri(url) }
                .onFailure { Toast.makeText(ctx, noBrowser, Toast.LENGTH_SHORT).show() }
        }
    }
    var confirmRewrite by remember { mutableStateOf(false) }
    var openService by rememberSaveable { mutableStateOf<SourceId?>(null) }
    var showLicenses by remember { mutableStateOf(false) }
    var versionTaps by rememberSaveable { mutableIntStateOf(0) }
    val hcAvailable = ui.availability == HealthConnectGateway.Availability.AVAILABLE

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = spacing.lg),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        // ---- Services ----
        SectionTitle(stringResource(R.string.section_services))
        SectionCard {
            ui.services.forEach { (source, service) ->
                ServiceRow(source, service) {
                    if (service.state == ServiceState.NOT_CONNECTED) actions.service.onLogin(source) else openService = source
                }
            }
        }

        // ---- Sync ----
        SectionTitle(stringResource(R.string.section_sync))
        SectionCard {
            Column(Modifier.padding(horizontal = spacing.lg, vertical = spacing.md), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                Text(stringResource(R.string.period_hint), style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                    listOf(7, 30, 90, 365).forEach { d ->
                        FilterChip(selected = ui.windowDays == d, onClick = { actions.onWindow(d) }, label = { Text(daysText(d)) })
                    }
                }
                Text(stringResource(R.string.older_days_untouched),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            SettingsRow(Icons.Filled.Search, stringResource(R.string.preview), stringResource(R.string.preview_sub),
                enabled = ui.services.connected().isNotEmpty(), onClick = actions.onPreview)
            SettingsRow(Icons.Filled.Refresh, stringResource(R.string.rewrite), stringResource(R.string.rewrite_sub),
                enabled = ui.permissionsOk && ui.services.connected().isNotEmpty() && !ui.running) { confirmRewrite = true }
        }

        // ---- Health Connect ----
        SectionTitle(stringResource(R.string.section_health_connect))
        SectionCard {
            SettingsRow(
                Icons.Filled.Favorite,
                stringResource(R.string.hc_status),
                stringResource(when {
                    !hcAvailable -> R.string.hc_status_unavailable
                    ui.permissionsOk -> R.string.hc_status_ready
                    else -> R.string.hc_status_missing
                }),
                trailing = {
                    if (hcAvailable && ui.permissionsOk) Pill(stringResource(R.string.status_ok_short),
                        MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
                },
                onClick = if (hcAvailable && !ui.permissionsOk) actions.onGrantPermissions else null,
            )
            if (hcAvailable) SettingsRow(Icons.Filled.Home, stringResource(R.string.open_hc), stringResource(R.string.open_hc_sub),
                onClick = actions.onOpenHealthConnect)
        }

        // ---- Calories ----
        SectionTitle(stringResource(R.string.section_calories))
        CaloriesCard(ui.calories, hcAvailable, actions)

        // ---- Appearance ----
        SectionTitle(stringResource(R.string.section_appearance))
        SectionCard {
            Column(Modifier.padding(horizontal = spacing.lg, vertical = spacing.md), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                Text(stringResource(R.string.theme_mode), style = MaterialTheme.typography.bodyMedium)
                val modes = listOf(ThemeMode.SYSTEM to R.string.theme_system, ThemeMode.LIGHT to R.string.theme_light, ThemeMode.DARK to R.string.theme_dark)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    modes.forEachIndexed { i, (mode, label) ->
                        SegmentedButton(
                            selected = ui.appearance.mode == mode,
                            onClick = { actions.onThemeMode(mode) },
                            shape = SegmentedButtonDefaults.itemShape(i, modes.size),
                        ) { Text(stringResource(label)) }
                    }
                }
            }
            if (ui.dynamicColorSupported) SettingsRow(
                Icons.Filled.Star, stringResource(R.string.dynamic_color),
                stringResource(R.string.dynamic_color_sub, stringResource(R.string.app_name)),
                checked = ui.appearance.dynamicColor,
                onClick = { actions.onDynamicColor(!ui.appearance.dynamicColor) },
            )
        }

        // ---- About ----
        SectionTitle(stringResource(R.string.section_about))
        val privacyUrl = urlPrivacy()
        val homepageUrl = urlHomepage()
        SectionCard {
            SettingsRow(Icons.Filled.Lock, stringResource(R.string.privacy_policy)) { openLink(privacyUrl) }
            SettingsRow(Icons.Filled.Home, stringResource(R.string.homepage)) { openLink(homepageUrl) }
            SettingsRow(Icons.Filled.Build, stringResource(R.string.source_code), stringResource(R.string.source_code_sub)) { openLink(URL_SOURCE) }
            SettingsRow(Icons.Filled.Warning, stringResource(R.string.report_bug)) { openLink(URL_ISSUES) }
            SettingsRow(Icons.Filled.DateRange, stringResource(R.string.changelog)) { openLink(URL_CHANGELOG) }
            SettingsRow(Icons.AutoMirrored.Filled.List, stringResource(R.string.licenses)) { showLicenses = true }
            SettingsRow(
                Icons.Filled.Info,
                stringResource(R.string.version),
                ui.versionName,
                trailing = {}, // no chevron: the row leads nowhere
                onClick = {
                    // Seven taps switch developer mode on, like Android's build number
                    versionTaps++
                    if (versionTaps >= DEV_TAPS && !ui.debugMode) { actions.onDebugMode(true); versionTaps = 0 }
                },
            )
        }

        // ---- Developer (only once switched on) ----
        AnimatedVisibility(ui.debugMode) {
            Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                SectionTitle(stringResource(R.string.section_developer))
                SectionCard {
                    SettingsRow(
                        Icons.Filled.Build, stringResource(R.string.dev_mode), stringResource(R.string.dev_mode_sub),
                        checked = ui.debugMode,
                        onClick = { actions.onDebugMode(!ui.debugMode) },
                    )
                }
            }
        }

        Text(
            stringResource(R.string.about_text, stringResource(R.string.app_name)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = spacing.xs, vertical = spacing.sm),
        )
        Spacer(Modifier.height(spacing.xl))
    }

    if (confirmRewrite) AlertDialog(
        onDismissRequest = { confirmRewrite = false },
        title = { Text(stringResource(R.string.rewrite_confirm_title)) },
        text = { Text(stringResource(R.string.rewrite_confirm_text, daysText(ui.windowDays))) },
        confirmButton = {
            TextButton(enabled = !ui.running, onClick = { actions.onRewrite(); confirmRewrite = false }) {
                Text(stringResource(R.string.rewrite_confirm))
            }
        },
        dismissButton = { TextButton(onClick = { confirmRewrite = false }) { Text(stringResource(R.string.cancel)) } },
    )
    openService?.let { source -> ui.services[source]?.let { ServiceSheet(source, it, actions.service) { openService = null } } }
    if (showLicenses) LicensesDialog { showLicenses = false }
}

@Composable
private fun CaloriesCard(ui: CaloriesUi, hcAvailable: Boolean, actions: SettingsActions) {
    val ctx = LocalContext.current
    val spacing = MaterialTheme.spacing
    SectionCard {
        SettingsRow(
            Icons.Filled.Star, stringResource(R.string.estimate_calories), stringResource(R.string.estimate_calories_sub),
            enabled = hcAvailable,
            checked = ui.enabled,
            onClick = { actions.onCalories(!ui.enabled) },
        )
        AnimatedVisibility(ui.enabled) {
            Column(Modifier.padding(horizontal = spacing.lg, vertical = spacing.sm), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                Text(stringResource(R.string.weight_from_hc_title), style = MaterialTheme.typography.titleSmall)
                if (!ui.granted) {
                    Text(stringResource(R.string.weight_permission_missing), color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = actions.onCaloriePermissions) { Text(stringResource(R.string.grant_permission)) }
                } else when (val w = ui.weight) {
                    WeightState.Unknown, WeightState.Loading -> Text(stringResource(R.string.reading), style = MaterialTheme.typography.bodyMedium)
                    WeightState.None -> Text(stringResource(R.string.weight_none_hint),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                    is WeightState.Error -> Text(stringResource(R.string.weight_read_failed, errorText(w.error)),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                    is WeightState.Found -> {
                        Text("${Fmt.num(w.reading.kg)} kg", style = MaterialTheme.typography.headlineSmall)
                        KeyValue(stringResource(R.string.measured), Fmt.dateTime(w.reading.measuredAtMs))
                        KeyValue(stringResource(R.string.source),
                            sourceLabel(ctx, w.reading.source, stringResource(R.string.source_self, stringResource(R.string.app_name))))
                    }
                }
                val cached = ui.cached
                if (ui.granted && ui.weight !is WeightState.Found && cached != null) {
                    Text(stringResource(R.string.last_used, Fmt.num(cached.kg), Fmt.dateTime(cached.readAtMs)), style = MaterialTheme.typography.bodySmall)
                }
                if (ui.granted) TextButton(onClick = actions.onRefreshWeight) { Text(stringResource(R.string.reread_weight)) }
                Text(
                    stringResource(R.string.calorie_formula_hint, Fmt.num(Mapper.MET_STRENGTH), Fmt.num(Mapper.MET_ENDURANCE),
                        (Mapper.MAX_COUNTED_REST_SECONDS / 60).toInt().let { pluralStringResource(R.plurals.minutes_count, it, it) }),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(stringResource(R.string.double_count_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
            }
        }
    }
}

/** Third-party software in the app and its licences. Names and licence titles are proper nouns, not UI text. */
private val LICENSES = listOf(
    "AndroidX (Activity, Compose, Core, DataStore, Health Connect, Lifecycle, WorkManager)" to "Apache License 2.0",
    "Kotlin, kotlinx.coroutines, kotlinx.serialization" to "Apache License 2.0",
    "Ktor" to "Apache License 2.0",
    "OkHttp, Okio" to "Apache License 2.0",
    "Manrope" to "SIL Open Font License 1.1",
)

@Composable
private fun LicensesDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.licenses)) },
        text = {
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.md)) {
                    Text(stringResource(R.string.licenses_intro), style = MaterialTheme.typography.bodyMedium)
                    LICENSES.forEach { (name, license) ->
                        Column {
                            Text(name, style = MaterialTheme.typography.titleSmall)
                            Text(license, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
    )
}

/** App label for a package, else the package name (Android does not always expose other packages). */
private fun sourceLabel(ctx: android.content.Context, pkg: String, self: String): String {
    if (pkg == ctx.packageName) return self
    return runCatching {
        val pm = ctx.packageManager
        "${pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0))} ($pkg)"
    }.getOrDefault(pkg)
}

private const val URL_SOURCE = "https://github.com/kvn-stgl/lanista-sync"
private const val URL_ISSUES = "https://github.com/kvn-stgl/lanista-sync/issues"
private const val URL_CHANGELOG = "https://github.com/kvn-stgl/lanista-sync/blob/main/CHANGELOG.md"

private const val URL_SITE = "https://kvn-stgl.github.io/lanista-sync/"

/** The website exists in German and English; the strings hold the paths for the app's language. */
@Composable
private fun urlHomepage() = URL_SITE + stringResource(R.string.url_home_path)

@Composable
private fun urlPrivacy() = URL_SITE + stringResource(R.string.url_privacy_path)
