package gdn.stieglitz.lanistasync.ui

import android.content.Intent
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
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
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
        SectionTitle("Zeitraum")
        OutlinedCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Wie weit zurück synchronisiert wird (automatisch alle 6 Stunden).",
                    style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(7, 30, 90, 365).forEach { d ->
                        FilterChip(selected = windowDays == d, onClick = { vm.setWindow(d) },
                            label = { Text(if (d == 365) "1 Jahr" else "$d Tage") })
                    }
                }
                Text("Ältere Tage in Health Connect bleiben unverändert.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        SectionTitle("Health Connect")
        OutlinedCard {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                ListItem(
                    content = { Text("Status") },
                    supportingContent = {
                        Text(when {
                            availability != HealthConnectGateway.Availability.AVAILABLE -> "Nicht verfügbar oder Update nötig"
                            permissionsOk -> "Bereit: Schreibrechte für Training, Gewicht, Distanz"
                            else -> "Berechtigungen fehlen (siehe Übersicht)"
                        })
                    },
                )
                if (availability == HealthConnectGateway.Availability.AVAILABLE) {
                    ClickableRow("Health Connect öffnen", "Daten ansehen, Berechtigungen verwalten", Icons.Filled.Favorite) {
                        ctx.startActivity(Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS))
                    }
                }
                ClickableRow("Zeitraum komplett neu schreiben", "Hilft, wenn in Health Connect etwas fehlt", Icons.Filled.Refresh) {
                    confirmRewrite = true
                }
            }
        }

        SectionTitle("Kalorien")
        CaloriesCard(vm)

        SectionTitle("Konto")
        OutlinedCard {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                ClickableRow("Von Lanista abmelden", "Bereits übertragene Daten bleiben in Health Connect",
                    Icons.AutoMirrored.Filled.ExitToApp) { confirmLogout = true }
            }
        }

        SectionTitle("Entwickler")
        OutlinedCard {
            ListItem(
                content = { Text("Entwicklermodus") },
                supportingContent = { Text("Zeigt den Debug-Tab mit Anfragen, Antworten, Sync-Entscheidungen und Rohdaten.") },
                trailingContent = { Switch(checked = debugMode, onCheckedChange = vm::setDebugMode) },
            )
        }

        SectionTitle("Über")
        Text(
            "Lanista Sync nutzt die inoffizielle Schnittstelle der Lanista-App für dein eigenes Konto. " +
                "Ändert Lanista die App, kann der Sync ohne Vorwarnung ausfallen.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp).fillMaxWidth())
    }

    if (confirmRewrite) AlertDialog(
        onDismissRequest = { confirmRewrite = false },
        title = { Text("Zeitraum neu schreiben?") },
        text = { Text("Alle Trainingstage der letzten $windowDays Tage werden erneut aus Lanista gelesen und in Health Connect ersetzt. Das braucht mehr Anfragen als ein normaler Sync.") },
        confirmButton = { TextButton(enabled = !running, onClick = { vm.syncNow(force = true); confirmRewrite = false }) { Text("Neu schreiben") } },
        dismissButton = { TextButton(onClick = { confirmRewrite = false }) { Text("Abbrechen") } },
    )
    if (confirmLogout) AlertDialog(
        onDismissRequest = { confirmLogout = false },
        title = { Text("Abmelden?") },
        text = { Text("Der automatische Sync stoppt, bis du dich wieder anmeldest.") },
        confirmButton = { TextButton(onClick = { vm.logout(); confirmLogout = false }) { Text("Abmelden") } },
        dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text("Abbrechen") } },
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

    OutlinedCard {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
            ListItem(
                content = { Text("Kalorien schätzen") },
                supportingContent = { Text("Schreibt geschätzte Aktivkalorien pro Trainingstag nach Health Connect.") },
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
            if (enabled) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Körpergewicht aus Health Connect", style = MaterialTheme.typography.titleSmall)
                    when {
                        !granted -> {
                            Text("Die Berechtigung zum Lesen des Gewichts fehlt.", color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium)
                            TextButton(onClick = ::requestPermissions) { Text("Berechtigung erteilen") }
                        }
                        else -> when (val w = weight) {
                            WeightState.Unknown, WeightState.Loading -> Text("Lese …", style = MaterialTheme.typography.bodyMedium)
                            WeightState.None -> Text(
                                "Kein Gewicht gefunden. Health Connect gibt nur Werte bis 30 Tage vor der Freigabe heraus. " +
                                    "Ohne Gewicht werden keine Kalorien geschätzt.",
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
                            )
                            is WeightState.Error -> Text("Lesen fehlgeschlagen: ${w.message}",
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                            is WeightState.Found -> {
                                Text("${Fmt.num(w.reading.kg)} kg", style = MaterialTheme.typography.headlineSmall)
                                KeyValue("Gemessen", Fmt.dateTime(w.reading.measuredAtMs))
                                KeyValue("Quelle", sourceLabel(ctx, w.reading.source))
                            }
                        }
                    }
                    if (granted && weight !is WeightState.Found && cached != null) {
                        Text("Zuletzt verwendet: ${Fmt.num(cached!!.kg)} kg (gelesen ${Fmt.dateTime(cached!!.readAtMs)})",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    if (granted) TextButton(onClick = { vm.refreshWeight() }) { Text("Gewicht neu lesen") }
                    Text(
                        "Konservative Schätzung: (MET - 1) × Gewicht × aktive Zeit, abgerundet. " +
                            "MET ${Fmt.num(Mapper.MET_STRENGTH)} für Krafttraining, ${Fmt.num(Mapper.MET_ENDURANCE)} für Ausdauer. " +
                            "Aktive Zeit = Sätze plus höchstens ${Mapper.MAX_COUNTED_REST_SECONDS / 60} Minuten Pause je Satz. " +
                            "Im Hintergrund wird der zuletzt hier gelesene Wert verwendet, falls Health Connect das Lesen dort nicht erlaubt.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "Trägst du beim Training eine Uhr, die selbst Kalorien schreibt, können sie doppelt gezählt werden.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary,
                    )
                }
            }
        }
    }
}

/** App-Name zum Paket, sonst der Paketname (Android zeigt fremde Pakete nicht immer an). */
private fun sourceLabel(ctx: android.content.Context, pkg: String): String {
    if (pkg == ctx.packageName) return "Lanista Sync (aus Lanista übernommen)"
    return runCatching {
        val pm = ctx.packageManager
        "${pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0))} ($pkg)"
    }.getOrDefault(pkg)
}
