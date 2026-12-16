package gdn.stieglitz.lanistasync.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import gdn.stieglitz.lanistasync.data.Ledger
import gdn.stieglitz.lanistasync.data.LedgerDay
import gdn.stieglitz.lanistasync.data.LedgerStatus

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrainingsScreen(vm: MainViewModel) {
    val ledger by vm.ledger.collectAsStateWithLifecycle()
    val preview by vm.preview.collectAsStateWithLifecycle()
    val debugMode by vm.debugMode.collectAsStateWithLifecycle()
    var mode by rememberSaveable { mutableIntStateOf(0) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }

    val shownLedger = if (mode == 0) ledger else (preview as? PreviewState.Ready)?.ledger ?: Ledger()

    Column(Modifier.fillMaxSize()) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            listOf("Übertragen", "Vorschau").forEachIndexed { i, label ->
                SegmentedButton(
                    selected = mode == i,
                    onClick = { mode = i },
                    shape = SegmentedButtonDefaults.itemShape(i, 2),
                ) { Text(label) }
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (mode == 1) item { PreviewHeader(vm, preview) }
            val days = shownLedger.days.values.sortedByDescending { it.day }
            if (mode == 0 && days.isEmpty()) item {
                EmptyHint("Noch keine Trainings übertragen. Starte in der Übersicht einen Sync oder sieh dir die Vorschau an.")
            }
            days.groupBy { it.day.take(7) }.forEach { (_, monthDays) ->
                item(key = "h-${mode}-${monthDays.first().day.take(7)}") { SectionTitle(Fmt.month(monthDays.first().day)) }
                items(monthDays, key = { "d-$mode-${it.day}" }) { d -> DayCard(d) { selected = d.day } }
            }
            val weights = shownLedger.weights.values.sortedByDescending { it.date }
            if (weights.isNotEmpty()) {
                item { SectionTitle("Körpergewicht") }
                items(weights, key = { "w-$mode-${it.lanistaId}" }) { w ->
                    OutlinedCard(Modifier.fillMaxWidth()) {
                        ListItem(
                            content = { Text("${Fmt.num(w.kg)} kg") },
                            supportingContent = { Text(Fmt.dayLong(w.date)) },
                            trailingContent = { StatusPill(w.status) },
                        )
                    }
                }
            }
        }
    }

    val day = selected?.let { shownLedger.days[it] }
    if (day != null) {
        ModalBottomSheet(onDismissRequest = { selected = null }, sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))) {
            DayDetail(day, debugMode)
        }
    }
}

@Composable
private fun PreviewHeader(vm: MainViewModel, preview: PreviewState) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Search, null)
                Spacer(Modifier.width(10.dp))
                Text("Was würde übertragen?", style = MaterialTheme.typography.titleMedium)
            }
            Text(
                "Die Vorschau liest deine Einträge aus Lanista und zeigt, wie sie in Health Connect ankommen würden. " +
                    "Es wird nichts geschrieben.",
                style = MaterialTheme.typography.bodyMedium,
            )
            when (preview) {
                PreviewState.Loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.padding(end = 12.dp))
                    Text("Lese Lanista …")
                }
                is PreviewState.Error -> Text(preview.message, color = MaterialTheme.colorScheme.error)
                is PreviewState.Ready -> Text(
                    "${preview.ledger.days.size} Trainingstage und ${preview.ledger.weights.size} Gewichtswerte gefunden " +
                        "(${preview.requests} Anfragen an Lanista).",
                    style = MaterialTheme.typography.bodySmall,
                )
                PreviewState.None -> Unit
            }
            Row {
                Button(onClick = { vm.runPreview() }, enabled = preview != PreviewState.Loading) {
                    Text(if (preview is PreviewState.Ready) "Neu laden" else "Vorschau laden")
                }
                if (preview is PreviewState.Ready) TextButton(onClick = { vm.clearPreview() }) { Text("Verwerfen") }
            }
        }
    }
}

@Composable
private fun EmptyHint(text: String) {
    Row(Modifier.padding(vertical = 24.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Info, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DayDetail(day: LedgerDay, debugMode: Boolean) {
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(Fmt.dayLong(day.day), style = MaterialTheme.typography.headlineSmall)
                Text("${day.exercises.size} Übungen · ${day.setCount} Sätze · ${Fmt.num(day.volumeKg)} kg",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            StatusPill(day.status)
        }

        // ---- Lanista-Seite ----
        SectionTitle("Aus Lanista")
        day.exercises.forEach { ex ->
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(ex.name ?: "Übung ${ex.exerciseId}", style = MaterialTheme.typography.titleMedium)
                    ex.segmentType?.let {
                        Text("→ Health Connect: $it", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    }
                    ex.sets.forEachIndexed { i, s ->
                        Row {
                            Text("Satz ${i + 1}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(64.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            val count = if (s.countUnit == "Wiederholungen") "${s.count} ×" else "${s.count} ${s.countUnit} ·"
                            Text("$count ${Fmt.num(s.value)} ${s.unit}", style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                            Text(Fmt.time(s.time), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (debugMode) Text(
                            "id=${s.lanistaId} execution_date=${s.rawExecutionDate} last_change=${s.rawLastChange} round=${s.rawRound}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // ---- Health-Connect-Seite ----
        day.hc?.let { hc ->
            SectionTitle("So steht es in Health Connect")
            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.primaryContainer) {
                Column(Modifier.padding(14.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${hc.exerciseType}, ${Fmt.time(hc.start)} bis ${Fmt.time(hc.end)} (${Fmt.minutes(hc.start, hc.end)} Min.)",
                        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Text("${hc.segments.size} Segmente mit Wiederholungen" +
                        if (hc.distanceMeters > 0) ", Distanz ${Fmt.num(hc.distanceMeters / 1000)} km" else "",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        hc.segments.groupingBy { it.type }.eachCount().forEach { (type, n) ->
                            AssistChip(onClick = {}, label = { Text("$type × $n") })
                        }
                    }
                    hc.notes?.let {
                        HorizontalDivider()
                        Text("Notizen", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                }
            }
            if (debugMode) {
                SectionTitle("Records (Entwickler)")
                KeyValue("clientRecordId", hc.clientRecordId, mono = true)
                KeyValue("clientRecordVersion", hc.clientRecordVersion.toString(), mono = true)
                KeyValue("Distanz-Records", hc.distanceRecordIds.joinToString().ifEmpty { "keine" }, mono = true)
                hc.segments.forEach { KeyValue(it.type, "${Fmt.time(it.start)} bis ${Fmt.time(it.end)}, ${it.repetitions} Wdh.", mono = true) }
            }
        }

        // ---- Kalorien ----
        day.calories?.let { c ->
            SectionTitle("Geschätzte Kalorien")
            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.tertiaryContainer) {
                Column(Modifier.padding(14.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${Fmt.num(c.kcal)} kcal aktiv", style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer)
                    Text(
                        "(${Fmt.num(c.met)} MET - 1) × ${Fmt.num(c.weight.kg)} kg × ${c.minutes} Min. aktive Zeit, abgerundet. " +
                            "Gewicht aus Health Connect vom ${Fmt.dateTime(c.weight.measuredAtMs)}.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                    if (debugMode) Text("clientRecordId=${c.clientRecordId} source=${c.weight.source}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onTertiaryContainer)
                }
            }
        }

        // ---- Nicht uebertragbar ----
        if (day.notTransferred.isNotEmpty()) {
            SectionTitle("Nicht in Health Connect abbildbar")
            day.notTransferred.forEach {
                Row { Text("•  ", color = MaterialTheme.colorScheme.onSurfaceVariant); Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
        }
        if (day.status == LedgerStatus.SYNCED) {
            Text("Übertragen ${Fmt.dateTime(day.syncedAtMs)}", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(24.dp))
    }
}
