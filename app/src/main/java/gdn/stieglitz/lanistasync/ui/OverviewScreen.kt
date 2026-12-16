package gdn.stieglitz.lanistasync.ui

import androidx.compose.ui.res.stringResource
import gdn.stieglitz.lanistasync.R
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import gdn.stieglitz.lanistasync.data.Ledger
import gdn.stieglitz.lanistasync.data.LedgerStatus
import gdn.stieglitz.lanistasync.sync.HealthConnectGateway
import java.time.LocalDate

@Composable
fun OverviewScreen(vm: MainViewModel, openTrainings: () -> Unit) {
    val availability by vm.availability.collectAsStateWithLifecycle()
    val permissionsOk by vm.permissionsOk.collectAsStateWithLifecycle()
    val report by vm.lastReport.collectAsStateWithLifecycle()
    val running by vm.syncRunning.collectAsStateWithLifecycle()
    val next by vm.nextAutoSyncMs.collectAsStateWithLifecycle()
    val ledger by vm.ledger.collectAsStateWithLifecycle()
    val windowDays by vm.windowDays.collectAsStateWithLifecycle()

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshHealth() }
    val ready = availability == HealthConnectGateway.Availability.AVAILABLE && permissionsOk

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // ---- Status + Sync ----
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
            Column(Modifier.padding(20.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val ok = report?.ok
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        when { running -> Icons.Filled.Refresh; ok == false -> Icons.Filled.Warning; else -> Icons.Filled.CheckCircle },
                        null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(28.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        when {
                            running -> stringResource(R.string.status_syncing)
                            report == null -> stringResource(R.string.status_never)
                            ok == true -> stringResource(R.string.status_ok)
                            else -> stringResource(R.string.status_failed)
                        },
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                if (running) LinearProgressIndicator(Modifier.fillMaxWidth())
                report?.let {
                    val ago = Fmt.relative(it.finishedAtEpochMs).replaceFirstChar(Char::uppercase)
                    val text = reportText(it)
                    Text(
                        if (text.isEmpty()) ago else "$ago: $text",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                next?.takeIf { ready }?.let {
                    Text(stringResource(R.string.next_run, Fmt.relative(it), daysText(windowDays)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f))
                }
                Button(
                    onClick = { vm.syncNow() },
                    enabled = ready && !running,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {
                    if (running) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    else {
                        Icon(Icons.Filled.Refresh, null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.sync_now))
                    }
                }
            }
        }

        // ---- Health Connect ----
        if (!ready) HealthConnectCard(vm, availability, permissionsOk)

        // ---- Stats ----
        val since = LocalDate.now().minusDays(29).toString()
        val recent = ledger.days.values.filter { it.status == LedgerStatus.SYNCED && it.day >= since }
        SectionTitle(stringResource(R.string.stats_title))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("${recent.size}", stringResource(R.string.stat_training_days))
            StatTile("${recent.sumOf { it.setCount }}", stringResource(R.string.stat_sets))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("${Fmt.num(recent.sumOf { it.volumeKg } / 1000.0)} t", stringResource(R.string.stat_volume))
            WeightTile(vm, ledger)
        }

        // ---- Latest trainings ----
        val latest = ledger.days.values.filter { it.status != LedgerStatus.DELETED }.sortedByDescending { it.day }.take(3)
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle(stringResource(R.string.recent_title), Modifier.weight(1f))
            if (ledger.days.isNotEmpty()) TextButton(onClick = openTrainings) { Text(stringResource(R.string.show_all)) }
        }
        if (latest.isEmpty()) {
            Text(
                stringResource(R.string.nothing_transferred),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        latest.forEach { DayCard(it, onClick = openTrainings) }
        Spacer(Modifier.height(16.dp))
    }
}

/**
 * Latest body weight: from Health Connect (any app, e.g. a scale or Fitbit),
 * else the value last transferred from Lanista.
 */
@Composable
private fun RowScope.WeightTile(vm: MainViewModel, ledger: Ledger) {
    val weight by vm.weight.collectAsStateWithLifecycle()
    val cached by vm.cachedWeight.collectAsStateWithLifecycle()
    val readGranted by vm.weightReadGranted.collectAsStateWithLifecycle()
    val availability by vm.availability.collectAsStateWithLifecycle()
    val launcher = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { vm.refreshHealth() }
    val hc = (weight as? WeightState.Found)?.reading ?: cached.takeIf { readGranted }
    val lanista = ledger.weights.values.filter { it.status == LedgerStatus.SYNCED }.maxByOrNull { it.date }
    val label = stringResource(R.string.stat_body_weight)
    when {
        hc != null -> StatTile("${Fmt.num(hc.kg)} kg", label, stringResource(R.string.weight_from_hc, Fmt.dateTime(hc.measuredAtMs)))
        lanista != null -> StatTile("${Fmt.num(lanista.kg)} kg", label, stringResource(R.string.weight_from_lanista, Fmt.dayShort(lanista.date)))
        !readGranted && availability == HealthConnectGateway.Availability.AVAILABLE ->
            StatTile(stringResource(R.string.weight_show), label, stringResource(R.string.weight_tap_to_read)) {
                launcher.launch(setOf(HealthConnectGateway.READ_WEIGHT))
            }
        weight is WeightState.Loading -> StatTile("…", label)
        weight is WeightState.Error -> StatTile(stringResource(R.string.weight_error), label, errorText((weight as WeightState.Error).error))
        else -> StatTile(stringResource(R.string.weight_none), label, stringResource(R.string.weight_not_found))
    }
}

@Composable
fun HealthConnectCard(vm: MainViewModel, availability: HealthConnectGateway.Availability, permissionsOk: Boolean) {
    val ctx = LocalContext.current
    val launcher = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { vm.refreshHealth() }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
            IconBadge(Icons.Filled.Favorite, MaterialTheme.colorScheme.onTertiary, MaterialTheme.colorScheme.tertiary)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.hc_setup_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onTertiaryContainer)
                when (availability) {
                    HealthConnectGateway.Availability.UNAVAILABLE ->
                        Text(stringResource(R.string.hc_unavailable), color = MaterialTheme.colorScheme.onTertiaryContainer)
                    HealthConnectGateway.Availability.UPDATE_REQUIRED -> {
                        Text(stringResource(R.string.hc_update_required), color = MaterialTheme.colorScheme.onTertiaryContainer)
                        FilledTonalButton(onClick = {
                            ctx.startActivity(Intent(Intent.ACTION_VIEW,
                                "market://details?id=com.google.android.apps.healthdata&url=healthconnect%3A%2F%2Fonboarding".toUri()))
                        }) { Text(stringResource(R.string.open_play_store)) }
                    }
                    HealthConnectGateway.Availability.AVAILABLE -> if (!permissionsOk) {
                        Text(stringResource(R.string.hc_grant_hint),
                            color = MaterialTheme.colorScheme.onTertiaryContainer)
                        FilledTonalButton(onClick = { launcher.launch(HealthConnectGateway.PERMISSIONS) }) { Text(stringResource(R.string.grant_permissions)) }
                    }
                }
            }
        }
    }
}
