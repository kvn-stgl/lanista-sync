package gdn.stieglitz.gymsync.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import gdn.stieglitz.gymsync.R
import gdn.stieglitz.gymsync.data.Ledger
import gdn.stieglitz.gymsync.data.DuplicateChoice
import gdn.stieglitz.gymsync.data.LedgerStatus
import gdn.stieglitz.gymsync.data.LedgerWeight
import gdn.stieglitz.gymsync.data.ServiceState
import gdn.stieglitz.gymsync.data.SourceId
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import gdn.stieglitz.gymsync.data.LedgerDay
import gdn.stieglitz.gymsync.data.SourceReport
import gdn.stieglitz.gymsync.data.SyncOutcome
import gdn.stieglitz.gymsync.data.SyncReport
import gdn.stieglitz.gymsync.data.WeightReading
import gdn.stieglitz.gymsync.sync.HealthConnectGateway
import gdn.stieglitz.gymsync.sync.SourcePermissions
import gdn.stieglitz.gymsync.ui.theme.spacing
import java.time.LocalDate

/** Everything the overview shows, so it can be rendered without a ViewModel (tests, previews). */
data class OverviewUi(
    val availability: HealthConnectGateway.Availability,
    val permissionsOk: Boolean,
    val report: SyncReport?,
    val running: Boolean,
    val nextAutoSyncMs: Long?,
    val ledger: Ledger,
    val windowDays: Int,
    val weight: WeightTile,
    /** Developer mode: the day details show raw data too */
    val debugMode: Boolean = false,
    val services: Map<SourceId, ServiceState> = mapOf(SourceId.LANISTA to ServiceState.CONNECTED),
    val duplicateChoices: Map<String, DuplicateChoice> = emptyMap(),
    /** Lanista Sync is still installed, so nothing is synced */
    val oldApp: Boolean = false,
    val today: LocalDate = LocalDate.now(),
    /** Reference for "5 minutes ago"; fixed in screenshot tests */
    val nowMs: Long = System.currentTimeMillis(),
) {
    val anyConnected get() = ServiceState.CONNECTED in services.values
    /** Per service, if the last sync read more than one; a single one is what the report says anyway */
    val serviceReports get() = report?.sources.orEmpty().filter { services[it.source] != ServiceState.NOT_CONNECTED }.takeIf { it.size > 1 }.orEmpty()
    val ready get() = anyConnected && availability == HealthConnectGateway.Availability.AVAILABLE && permissionsOk
}

/** What the body weight tile shows. */
sealed interface WeightTile {
    data class FromHealthConnect(val reading: WeightReading) : WeightTile
    data class FromLanista(val weight: LedgerWeight) : WeightTile
    data object NeedsPermission : WeightTile
    data object Loading : WeightTile
    data class Failed(val error: Throwable) : WeightTile
    data object None : WeightTile
}

class OverviewActions(
    val onSync: () -> Unit = {},
    val onOpenTrainings: () -> Unit = {},
    val onGrantPermissions: () -> Unit = {},
    val onReadWeight: () -> Unit = {},
    val onLogin: (SourceId) -> Unit = {},
    val onDuplicateChoice: (id: String, DuplicateChoice) -> Unit = { _, _ -> },
)

@Composable
fun OverviewScreen(vm: MainViewModel, openTrainings: () -> Unit) {
    val debugMode by vm.debugMode.collectAsStateWithLifecycle()
    val availability by vm.availability.collectAsStateWithLifecycle()
    val permissionsOk by vm.permissionsOk.collectAsStateWithLifecycle()
    val report by vm.lastReport.collectAsStateWithLifecycle()
    val running by vm.syncRunning.collectAsStateWithLifecycle()
    val next by vm.nextAutoSyncMs.collectAsStateWithLifecycle()
    val ledger by vm.ledger.collectAsStateWithLifecycle()
    val windowDays by vm.windowDays.collectAsStateWithLifecycle()
    val weight by vm.weight.collectAsStateWithLifecycle()
    val cached by vm.cachedWeight.collectAsStateWithLifecycle()
    val readGranted by vm.weightReadGranted.collectAsStateWithLifecycle()

    val services = vm.services.collectAsStateWithLifecycle().value.orEmpty()
    val choices by vm.duplicateChoices.collectAsStateWithLifecycle()
    val oldApp by vm.oldApp.collectAsStateWithLifecycle()
    val login = rememberServiceLogin(vm, askPermissions = true)

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshHealth() }
    val permissions = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { vm.refreshHealth() }

    // Latest body weight: from Health Connect (any app, e.g. a scale), else the value last taken from Lanista
    val hc = (weight as? WeightState.Found)?.reading ?: cached.takeIf { readGranted }
    val lanista = ledger.weights.values.filter { it.status == LedgerStatus.SYNCED }.maxByOrNull { it.date }
    val tile = when {
        hc != null -> WeightTile.FromHealthConnect(hc)
        lanista != null -> WeightTile.FromLanista(lanista)
        !readGranted && availability == HealthConnectGateway.Availability.AVAILABLE -> WeightTile.NeedsPermission
        weight is WeightState.Loading -> WeightTile.Loading
        weight is WeightState.Error -> WeightTile.Failed((weight as WeightState.Error).error)
        else -> WeightTile.None
    }

    OverviewContent(
        OverviewUi(availability, permissionsOk, report, running, next, ledger, windowDays, tile, debugMode = debugMode,
            services = services.mapValues { it.value.state }, duplicateChoices = choices, oldApp = oldApp),
        OverviewActions(
            onSync = { vm.syncNow() },
            onOpenTrainings = openTrainings,
            onGrantPermissions = { permissions.launch(SourcePermissions.requested(services.connected())) },
            onReadWeight = { permissions.launch(setOf(HealthConnectGateway.READ_WEIGHT)) },
            onLogin = login,
            onDuplicateChoice = vm::setDuplicateChoice,
        ),
    )
}

@Composable
fun OverviewContent(ui: OverviewUi, actions: OverviewActions, modifier: Modifier = Modifier) {
    val spacing = MaterialTheme.spacing
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = spacing.lg),
        verticalArrangement = Arrangement.spacedBy(spacing.lg),
    ) {
        if (ui.oldApp) OldAppCard() else StatusHero(ui, actions)
        AnimatedVisibility(!ui.anyConnected || ServiceState.LOGIN_NEEDED in ui.services.values) {
            ServicesCard(ui.services, actions.onLogin)
        }
        AnimatedVisibility(ui.anyConnected && !ui.ready) {
            HealthConnectCard(ui.availability, ui.permissionsOk, actions.onGrantPermissions)
        }

        // ---- Last weeks (only once something was transferred; zeros say nothing) ----
        if (ui.ledger.days.isNotEmpty()) {
            val since = ui.today.minusDays(STRIP_DAYS - 1L).toString()
            val recent = ui.ledger.days.values.filter { it.status == LedgerStatus.SYNCED && it.day >= since }
            SectionTitle(stringResource(R.string.stats_title))
            ActivityStrip(ui.ledger, ui.today)
            StatTiles(recent, ui.weight, actions.onReadWeight)
        } else if (ui.availability == HealthConnectGateway.Availability.AVAILABLE) {
            // Body weight comes from Health Connect and does not need any transferred training
            Row { WeightStatTile(ui.weight, actions.onReadWeight) }
        }

        // ---- Latest trainings ----
        val latest = ui.ledger.days.values.filter { it.status == LedgerStatus.SYNCED }.sortedByDescending { it.sortKey }.take(3)
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle(stringResource(R.string.recent_title), Modifier.weight(1f))
            if (ui.ledger.days.isNotEmpty()) TextButton(onClick = actions.onOpenTrainings) { Text(stringResource(R.string.show_all)) }
        }
        if (latest.isEmpty()) EmptyState(R.drawable.avd_empty, stringResource(R.string.nothing_transferred))
        // A tap opens the day's details right here; "show all" switches to the trainings tab
        var selected by rememberSaveable { mutableStateOf<String?>(null) }
        latest.forEach { day -> WorkoutCard(day, showDate = true) { selected = day.id } }
        selected?.let { ui.ledger.days[it] }?.let {
            DayDetailSheet(it, ui.debugMode, duplicateUi(it, ui.ledger, ui.duplicateChoices, ui.services.filterValues { s -> s == ServiceState.CONNECTED }.keys), actions.onDuplicateChoice) { selected = null }
        }
        Spacer(Modifier.height(spacing.lg))
    }
}

/** Two in a row; strength and endurance only show if there was any. */
@Composable
private fun StatTiles(recent: List<LedgerDay>, weight: WeightTile, onReadWeight: () -> Unit) {
    val spacing = MaterialTheme.spacing
    val sum = recent.fold(Figures()) { sum, day -> sum + day.figures }
    val tiles = buildList<@Composable RowScope.() -> Unit> {
        add { StatTile("${animatedCount(recent.distinctBy { it.day }.size, "days")}", stringResource(R.string.stat_training_days), icon = Icons.Filled.DateRange) }
        if (sum.sets > 0 || sum.enduranceSeconds == 0L) {
            add { StatTile("${animatedCount(sum.sets, "sets")}", stringResource(R.string.stat_sets), icon = Icons.AutoMirrored.Filled.List) }
            add {
                val tonnes = sum.volumeKg / 1000.0
                // Rounded while counting so the digits do not flicker; the exact value at the end
                val shown = animatedAmount(tonnes, "volume")
                StatTile("${Fmt.num(if (shown == tonnes) tonnes else Math.round(shown * 10) / 10.0)} t",
                    stringResource(R.string.stat_volume), icon = ImageVector.vectorResource(R.drawable.ic_kind_strength))
            }
        }
        if (sum.enduranceSeconds > 0) add {
            StatTile("${animatedCount(sum.enduranceMinutes, "endurance")} min", stringResource(R.string.type_endurance), icon = ImageVector.vectorResource(R.drawable.ic_kind_endurance))
        }
        if (sum.distanceMeters > 0) add {
            val km = Math.round(sum.distanceMeters / 100) / 10.0
            StatTile("${Fmt.num(Math.round(animatedAmount(km, "distance") * 10) / 10.0)} km", stringResource(R.string.metric_distance), icon = Icons.Filled.LocationOn)
        }
        add { WeightStatTile(weight, onReadWeight) }
    }
    tiles.chunked(2).forEach { pair ->
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.md)) { pair.forEach { it() } }
    }
}

/** Status card: what happened last, an illustration of it, and the sync button. */
@Composable
private fun StatusHero(ui: OverviewUi, actions: OverviewActions) {
    val scheme = MaterialTheme.colorScheme
    val spacing = MaterialTheme.spacing
    val report = ui.report
    val ok = report?.ok
    Surface(shape = MaterialTheme.shapes.extraLarge, color = scheme.primaryContainer) {
        Column(
            Modifier
                .background(Brush.verticalGradient(listOf(scheme.primaryContainer, scheme.surfaceContainerHigh.copy(alpha = 0.6f))))
                .padding(spacing.xl).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                    val status = when {
                        ui.running -> R.string.status_syncing
                        !ui.anyConnected -> R.string.status_no_service
                        report == null -> R.string.status_never
                        ok == true && ServiceState.LOGIN_NEEDED in ui.services.values -> R.string.status_partial
                        ok == true -> R.string.status_ok
                        ui.serviceReports.any { it.outcome == SyncOutcome.SUCCESS } -> R.string.status_partial
                        else -> R.string.status_failed
                    }
                    // One stable node with a polite live region, so TalkBack announces the new status
                    // once; the old and new text both exist while they animate, so they are hidden from it
                    val statusText = stringResource(status)
                    AnimatedContent(
                        status,
                        Modifier.clearAndSetSemantics { liveRegion = LiveRegionMode.Polite; contentDescription = statusText; heading() },
                        transitionSpec = Motion.swapUp(), label = "status",
                    ) {
                        Text(stringResource(it), style = MaterialTheme.typography.headlineSmall, color = scheme.onPrimaryContainer)
                    }
                    report?.let {
                        val ago = Fmt.relative(it.finishedAtEpochMs, ui.nowMs).replaceFirstChar(Char::uppercase)
                        // Several services have a line each below
                        val text = if (ui.serviceReports.isEmpty()) reportText(it) else if (it.weightMissing) stringResource(R.string.report_no_weight) else ""
                        Text(
                            if (text.isEmpty()) ago else "$ago: $text",
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onPrimaryContainer,
                        )
                    }
                }
                // Data in flight while syncing or before the first sync; check or wiggle once per result
                AnimatedIllustration(
                    when {
                        ui.running || report == null || !ui.anyConnected -> R.drawable.avd_connect
                        ok == true -> R.drawable.avd_success
                        else -> R.drawable.avd_error
                    },
                    Modifier.width(112.dp),
                    loop = ui.running || report == null,
                    playKey = report?.finishedAtEpochMs,
                )
            }
            ui.serviceReports.forEach { ServiceReportRow(it) }
            AnimatedVisibility(ui.running) { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            Button(
                onClick = actions.onSync,
                enabled = ui.ready && !ui.running,
                modifier = Modifier.fillMaxWidth().height(56.dp),
                contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
            ) {
                AnimatedContent(ui.running, transitionSpec = Motion.swapUp(), label = "syncButton") { busy ->
                    if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    else Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Refresh, null, Modifier.size(ButtonDefaults.IconSize))
                        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                        Text(stringResource(R.string.sync_now), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
            ui.nextAutoSyncMs?.takeIf { ui.ready }?.let {
                Text(
                    // Mid-sentence: "in 5 hours", not "In 5 hours"
                    stringResource(R.string.next_run, Fmt.relative(it, ui.nowMs).replaceFirstChar(Char::lowercase), daysText(ui.windowDays)),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onPrimaryContainer.copy(alpha = 0.8f),
                )
            }
        }
    }
}

/** How the last sync went for one of several services. */
@Composable
private fun ServiceReportRow(report: SourceReport) {
    val color = MaterialTheme.colorScheme.onPrimaryContainer
    Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        // Decorative: the text says whether it worked
        Icon(if (report.outcome == SyncOutcome.SUCCESS) Icons.Filled.CheckCircle else Icons.Filled.Warning, null, Modifier.size(20.dp), tint = color)
        Spacer(Modifier.width(MaterialTheme.spacing.md))
        Column {
            Text(stringResource(report.source.nameRes), style = MaterialTheme.typography.labelLarge, color = color)
            Text(sourceReportText(report), style = MaterialTheme.typography.bodySmall, color = color)
        }
    }
}

/**
 * The last 30 days (the same period as the stats below) as a strip of cells, today on the
 * right; filled where a training day reached Health Connect. Cells fill in one after the other.
 */
private const val STRIP_DAYS = 30

@Composable
private fun ActivityStrip(ledger: Ledger, today: LocalDate) {
    val scheme = MaterialTheme.colorScheme
    val days = (STRIP_DAYS - 1 downTo 0).map { today.minusDays(it.toLong()) }
    val trained = ledger.days.values.filter { it.status == LedgerStatus.SYNCED }.map { it.day }.toSet()
    val count = days.count { it.toString() in trained }
    val description = pluralStringResource(R.plurals.activity_description, count, count)
    var shown by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    Row(
        Modifier.fillMaxWidth().semantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        days.forEachIndexed { i, d ->
            val on = d.toString() in trained
            val alpha by animateFloatAsState(
                if (shown || !on) 1f else 0f,
                tween(Motion.SHORT, delayMillis = i * 12),
                label = "cell",
            )
            Box(
                // Layer first: it only fades what is drawn inside it, i.e. the background below
                Modifier.weight(1f).aspectRatio(0.5f).graphicsLayer { this.alpha = alpha }
                    .clip(MaterialTheme.shapes.extraSmall)
                    .background(if (on) scheme.primary else scheme.surfaceContainerHighest),
            )
        }
    }
}

@Composable
private fun RowScope.WeightStatTile(tile: WeightTile, onReadWeight: () -> Unit) {
    val label = stringResource(R.string.stat_body_weight)
    val icon = Icons.Filled.Person
    when (tile) {
        is WeightTile.FromHealthConnect -> StatTile("${Fmt.num(tile.reading.kg)} kg", label,
            stringResource(R.string.weight_from_hc, Fmt.dateTime(tile.reading.measuredAtMs)), icon)
        is WeightTile.FromLanista -> StatTile("${Fmt.num(tile.weight.kg)} kg", label,
            stringResource(R.string.weight_from_lanista, Fmt.dayShort(tile.weight.date)), icon)
        WeightTile.NeedsPermission -> StatTile(stringResource(R.string.weight_show), label,
            stringResource(R.string.weight_tap_to_read), icon, onClick = onReadWeight)
        WeightTile.Loading -> StatTile("…", label, icon = icon)
        is WeightTile.Failed -> StatTile(stringResource(R.string.weight_error), label, errorText(tile.error), icon)
        WeightTile.None -> StatTile(stringResource(R.string.weight_none), label, stringResource(R.string.weight_not_found), icon)
    }
}

/** Shown until Health Connect is installed and the permissions are granted. */
@Composable
fun HealthConnectCard(
    availability: HealthConnectGateway.Availability,
    permissionsOk: Boolean,
    onGrantPermissions: () -> Unit,
) {
    val ctx = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val spacing = MaterialTheme.spacing
    Surface(shape = MaterialTheme.shapes.extraLarge, color = scheme.tertiaryContainer) {
        Column(Modifier.padding(spacing.xl).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
            AnimatedIllustration(R.drawable.avd_health, Modifier.fillMaxWidth(0.6f).align(Alignment.CenterHorizontally), loop = true)
            Text(stringResource(R.string.hc_setup_title), style = MaterialTheme.typography.titleLarge, color = scheme.onTertiaryContainer)
            when (availability) {
                HealthConnectGateway.Availability.UNAVAILABLE ->
                    Text(stringResource(R.string.hc_unavailable), color = scheme.onTertiaryContainer)
                HealthConnectGateway.Availability.UPDATE_REQUIRED -> {
                    Text(stringResource(R.string.hc_update_required), color = scheme.onTertiaryContainer)
                    FilledTonalButton(onClick = {
                        ctx.startActivity(Intent(Intent.ACTION_VIEW,
                            "market://details?id=com.google.android.apps.healthdata&url=healthconnect%3A%2F%2Fonboarding".toUri()))
                    }) { Text(stringResource(R.string.open_play_store)) }
                }
                HealthConnectGateway.Availability.AVAILABLE -> if (!permissionsOk) {
                    Text(stringResource(R.string.hc_grant_hint), color = scheme.onTertiaryContainer)
                    Button(onClick = onGrantPermissions, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.grant_permissions)) }
                }
            }
        }
    }
}
