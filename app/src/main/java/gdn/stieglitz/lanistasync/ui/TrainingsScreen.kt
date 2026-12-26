package gdn.stieglitz.lanistasync.ui

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import gdn.stieglitz.lanistasync.R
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
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import gdn.stieglitz.lanistasync.data.DuplicateChoice
import gdn.stieglitz.lanistasync.data.Duplicates
import gdn.stieglitz.lanistasync.data.Ledger
import gdn.stieglitz.lanistasync.data.LedgerDay
import gdn.stieglitz.lanistasync.data.LedgerStatus
import gdn.stieglitz.lanistasync.data.SourceId
import gdn.stieglitz.lanistasync.ui.theme.spacing

@Composable
fun TrainingsScreen(vm: MainViewModel) {
    val ledger by vm.ledger.collectAsStateWithLifecycle()
    val preview by vm.preview.collectAsStateWithLifecycle()
    val debugMode by vm.debugMode.collectAsStateWithLifecycle()
    val choices by vm.duplicateChoices.collectAsStateWithLifecycle()
    val services by vm.services.collectAsStateWithLifecycle()
    TrainingsContent(ledger, preview, debugMode, onRunPreview = vm::runPreview, onClearPreview = vm::clearPreview,
        duplicateOf = { duplicateUi(it, ledger, choices, services.orEmpty().connected()) }, onDuplicateChoice = vm::setDuplicateChoice)
}

/** [initialMode] 0 shows what was transferred, 1 the preview straight from the services. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrainingsContent(
    ledger: Ledger,
    preview: PreviewState,
    debugMode: Boolean,
    onRunPreview: () -> Unit,
    onClearPreview: () -> Unit,
    initialMode: Int = 0,
    duplicateOf: (LedgerDay) -> DuplicateUi? = { null },
    onDuplicateChoice: (id: String, DuplicateChoice) -> Unit = { _, _ -> },
) {
    var mode by rememberSaveable { mutableIntStateOf(initialMode) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }

    val shownLedger = if (mode == 0) ledger else (preview as? PreviewState.Ready)?.ledger ?: Ledger()

    Column(Modifier.fillMaxSize()) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            listOf(stringResource(R.string.mode_transferred), stringResource(R.string.mode_preview)).forEachIndexed { i, label ->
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
            if (mode == 1) item { PreviewHeader(preview, onRunPreview, onClearPreview) }
            val days = shownLedger.days.values.sortedByDescending { it.sortKey }
            if (mode == 0 && days.isEmpty()) item {
                EmptyState(R.drawable.avd_empty, stringResource(R.string.empty_trainings))
            }
            days.groupBy { it.day.take(7) }.forEach { (_, monthDays) ->
                // Month header stays at the top while its days scroll by
                stickyHeader(key = "h-${mode}-${monthDays.first().day.take(7)}") {
                    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface) {
                        SectionTitle(Fmt.month(monthDays.first().day))
                    }
                }
                items(monthDays, key = { "d-$mode-${it.id}" }) { d -> DayCard(d, Modifier.animateItem()) { selected = d.id } }
            }
            val weights = shownLedger.weights.values.sortedByDescending { it.date }
            if (weights.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.stat_body_weight)) }
                items(weights, key = { "w-$mode-${it.ledgerId}" }) { w ->
                    SectionCard(Modifier.fillMaxWidth().animateItem()) {
                        CardListItem(
                            content = { Text("${Fmt.num(w.kg)} kg") },
                            supportingContent = { Text(Fmt.dayLong(w.date)) },
                            trailingContent = { StatusPill(w.status) },
                        )
                    }
                }
            }
        }
    }

    selected?.let { shownLedger.days[it] }?.let {
        // The preview only shows what would happen
        DayDetailSheet(it, debugMode, if (mode == 0) duplicateOf(it) else null, onDuplicateChoice) { selected = null }
    }
}

/** For a training that two services have. */
data class DuplicateUi(
    /** The workout that yields by default; the choice is stored for it */
    val id: String,
    val preferred: SourceId,
    val other: SourceId,
    val choice: DuplicateChoice,
    /** Whether the service can bring its workout to Health Connect: it is there already, or the service is connected */
    val preferredAvailable: Boolean = true,
    val otherAvailable: Boolean = true,
)

fun duplicateUi(
    day: LedgerDay, ledger: Ledger, choices: Map<String, DuplicateChoice>, connected: Set<SourceId>,
): DuplicateUi? = Duplicates.pair(day, ledger.days)?.let { (yielding, better) ->
    fun available(d: LedgerDay) = d.status == LedgerStatus.SYNCED || d.source in connected
    DuplicateUi(yielding.id, better.first().source, yielding.source, Duplicates.choice(yielding, choices),
        preferredAvailable = better.all(::available), otherAvailable = available(yielding))
}

/** The details of one training day in a bottom sheet; shared by the trainings list and the overview. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DayDetailSheet(
    day: LedgerDay,
    debugMode: Boolean,
    duplicate: DuplicateUi? = null,
    onDuplicateChoice: (id: String, DuplicateChoice) -> Unit = { _, _ -> },
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))) {
        DayDetail(day, debugMode, duplicate, onDuplicateChoice)
    }
}

@Composable
private fun PreviewHeader(preview: PreviewState, onRun: () -> Unit, onClear: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Search, null)
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.preview_title), style = MaterialTheme.typography.titleMedium)
            }
            Text(
                stringResource(R.string.preview_text),
                style = MaterialTheme.typography.bodyMedium,
            )
            when (preview) {
                PreviewState.Loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.padding(end = 12.dp))
                    Text(stringResource(R.string.preview_loading))
                }
                is PreviewState.Error -> Text(errorText(preview.error, preview.source), color = MaterialTheme.colorScheme.error)
                is PreviewState.Ready -> Text(
                    stringResource(
                        R.string.preview_result,
                        pluralStringResource(R.plurals.training_days_count, preview.ledger.days.size, preview.ledger.days.size),
                        pluralStringResource(R.plurals.weight_values_count, preview.ledger.weights.size, preview.ledger.weights.size),
                        pluralStringResource(R.plurals.requests_count, preview.requests, preview.requests),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
                PreviewState.None -> Unit
            }
            Row {
                Button(onClick = onRun, enabled = preview != PreviewState.Loading) {
                    Text(stringResource(if (preview is PreviewState.Ready) R.string.preview_reload else R.string.preview_load))
                }
                if (preview is PreviewState.Ready) TextButton(onClick = onClear) { Text(stringResource(R.string.preview_discard)) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DayDetail(
    day: LedgerDay,
    debugMode: Boolean,
    duplicate: DuplicateUi? = null,
    onDuplicateChoice: (id: String, DuplicateChoice) -> Unit = { _, _ -> },
) {
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(Fmt.dayLong(day.day), style = MaterialTheme.typography.headlineSmall)
                Text(listOf(
                        pluralStringResource(R.plurals.exercises_count, day.exercises.size, day.exercises.size),
                        pluralStringResource(R.plurals.sets_count, day.setCount, day.setCount),
                        "${Fmt.num(day.volumeKg)} kg",
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            StatusPill(day.status)
        }

        duplicate?.let { DuplicateCard(it) { choice -> onDuplicateChoice(it.id, choice) } }

        // ---- What the service has ----
        SectionTitle(stringResource(R.string.from_service, stringResource(day.source.nameRes)))
        day.exercises.forEach { ex ->
            SectionCard(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(ex.name ?: stringResource(R.string.exercise_fallback, ex.exerciseId), style = MaterialTheme.typography.titleMedium)
                    ex.segment?.let {
                        Text(stringResource(R.string.to_hc, segmentLabel(it)), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    }
                    ex.sets.forEachIndexed { i, s ->
                        Row {
                            Text(stringResource(R.string.set_n, i + 1), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(64.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            val count = when (s.trainingUnit) {
                                1 -> "${s.count} s ·"
                                2 -> "${s.count} min ·"
                                3 -> "${s.count} h ·"
                                else -> "${s.count} ×"
                            }
                            Text("$count ${Fmt.num(s.value)} ${s.unit}", style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                            Text(Fmt.time(s.time), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (debugMode) Text(
                            "id=${s.id} execution_date=${s.rawExecutionDate} last_change=${s.rawLastChange} round=${s.rawRound}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // ---- Health Connect side ----
        day.hc?.takeIf { day.status != LedgerStatus.DUPLICATE }?.let { hc ->
            SectionTitle(stringResource(R.string.in_hc_title))
            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.primaryContainer) {
                Column(Modifier.padding(14.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.session_line, exerciseTypeLabel(hc.type),
                            stringResource(R.string.time_range, Fmt.time(hc.start), Fmt.time(hc.end)),
                            Fmt.minutes(hc.start, hc.end).toInt().let { pluralStringResource(R.plurals.minutes_short, it, it) }),
                        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Text(listOfNotNull(
                            pluralStringResource(R.plurals.segments_with_reps, hc.segments.size, hc.segments.size),
                            if (hc.distanceMeters > 0) stringResource(R.string.distance_km, Fmt.num(hc.distanceMeters / 1000)) else null,
                        ).joinToString(", "),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        hc.segments.groupingBy { it.segmentType }.eachCount().forEach { (type, n) ->
                            AssistChip(onClick = {}, label = { Text("${segmentLabel(type)} × $n") })
                        }
                    }
                    hc.notes?.let {
                        HorizontalDivider()
                        Text(stringResource(R.string.notes), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                }
            }
            if (debugMode) {
                SectionTitle(stringResource(R.string.records_dev))
                KeyValue("clientRecordId", hc.clientRecordId, mono = true)
                KeyValue("clientRecordVersion", hc.clientRecordVersion.toString(), mono = true)
                KeyValue(stringResource(R.string.distance_records), hc.distanceRecordIds.joinToString().ifEmpty { stringResource(R.string.none) }, mono = true)
                hc.segments.forEach {
                    KeyValue(segmentLabel(it.segmentType), stringResource(R.string.time_range, Fmt.time(it.start), Fmt.time(it.end)) +
                        ", " + pluralStringResource(R.plurals.reps_count, it.repetitions, it.repetitions), mono = true)
                }
            }
        }

        // ---- Calories ----
        day.calories?.let { c ->
            SectionTitle(stringResource(R.string.calories_title))
            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.tertiaryContainer) {
                Column(Modifier.padding(14.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.kcal_active, Fmt.num(c.kcal)), style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer)
                    Text(
                        stringResource(R.string.kcal_formula, Fmt.num(c.met), Fmt.num(c.weight.kg),
                            c.minutes.toInt().let { pluralStringResource(R.plurals.minutes_short, it, it) },
                            Fmt.dateTime(c.weight.measuredAtMs)),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                    if (debugMode) Text("clientRecordId=${c.clientRecordId} source=${c.weight.source}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onTertiaryContainer)
                }
            }
        }

        // ---- Not transferable ----
        if (day.issues.isNotEmpty() && day.status != LedgerStatus.DUPLICATE) {
            SectionTitle(stringResource(R.string.not_representable))
            day.issues.forEach {
                Row { Text("•  ", color = MaterialTheme.colorScheme.onSurfaceVariant); Text(issueText(it), style = MaterialTheme.typography.bodyMedium) }
            }
        }
        if (day.status == LedgerStatus.SYNCED) {
            Text(stringResource(R.string.transferred_at, Fmt.dateTime(day.syncedAtMs)), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** Which of the two entries of the same training goes to Health Connect. */
@Composable
private fun DuplicateCard(ui: DuplicateUi, onChoice: (DuplicateChoice) -> Unit) {
    val preferred = stringResource(ui.preferred.nameRes)
    val other = stringResource(ui.other.nameRes)
    SectionTitle(stringResource(R.string.duplicate_title))
    SectionCard {
        Column(Modifier.padding(MaterialTheme.spacing.lg)) {
            Text(stringResource(R.string.duplicate_text, other, preferred), style = MaterialTheme.typography.bodyMedium)
            Column(Modifier.selectableGroup()) {
                RadioRow(stringResource(R.string.duplicate_preferred, preferred), ui.choice == DuplicateChoice.PREFERRED, enabled = ui.preferredAvailable) { onChoice(DuplicateChoice.PREFERRED) }
                RadioRow(stringResource(R.string.duplicate_other, other), ui.choice == DuplicateChoice.OTHER,
                    sub = stringResource(R.string.duplicate_other_sub, preferred), enabled = ui.otherAvailable) { onChoice(DuplicateChoice.OTHER) }
                RadioRow(stringResource(R.string.duplicate_both), ui.choice == DuplicateChoice.BOTH,
                    sub = stringResource(R.string.duplicate_both_sub), enabled = ui.preferredAvailable && ui.otherAvailable) { onChoice(DuplicateChoice.BOTH) }
            }
            val missing = if (!ui.otherAvailable) other else if (!ui.preferredAvailable) preferred else null
            if (missing != null) Text(stringResource(R.string.duplicate_unavailable, missing), style = MaterialTheme.typography.bodySmall)
        }
    }
}
