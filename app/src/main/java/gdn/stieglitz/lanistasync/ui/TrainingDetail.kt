package gdn.stieglitz.lanistasync.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import gdn.stieglitz.lanistasync.R
import gdn.stieglitz.lanistasync.data.DuplicateChoice
import gdn.stieglitz.lanistasync.data.Duplicates
import gdn.stieglitz.lanistasync.data.Ledger
import gdn.stieglitz.lanistasync.data.LedgerCalories
import gdn.stieglitz.lanistasync.data.LedgerDay
import gdn.stieglitz.lanistasync.data.LedgerExercise
import gdn.stieglitz.lanistasync.data.LedgerSet
import gdn.stieglitz.lanistasync.data.LedgerStatus
import gdn.stieglitz.lanistasync.data.MetricKind
import gdn.stieglitz.lanistasync.data.SourceId
import gdn.stieglitz.lanistasync.ui.theme.spacing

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
internal fun DayDetail(
    day: LedgerDay,
    debugMode: Boolean,
    duplicate: DuplicateUi? = null,
    onDuplicateChoice: (id: String, DuplicateChoice) -> Unit = { _, _ -> },
    /** Developers want to see the records right away */
    showStored: Boolean = debugMode,
) {
    val spacing = MaterialTheme.spacing
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = spacing.screen).navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
            Text(workoutTitle(day), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
            Text(Fmt.dayLong(day.day), style = MaterialTheme.typography.bodyLarge)
            val time = day.timeRange?.let { (start, end) -> stringResource(R.string.time_range, Fmt.time(start), Fmt.time(end)) }
            Text(listOfNotNull(time, figuresText(day).ifEmpty { null }).joinToString("\n"),
                style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            StatusPill(day.status)
        }

        duplicate?.let { DuplicateCard(it) { choice -> onDuplicateChoice(it.id, choice) } }

        // ---- What the service has ----
        SectionTitle(stringResource(R.string.from_service, stringResource(day.source.nameRes)))
        day.exercises.forEach { ExerciseCard(it, day.isEndurance(it), debugMode) }

        // ---- Calories ----
        day.calories?.let { CaloriesDetail(it, debugMode) }

        // ---- Health Connect side ----
        if (day.status != LedgerStatus.DUPLICATE && day.sessions.isNotEmpty()) StoredCard(day, debugMode, showStored)

        if (day.status == LedgerStatus.SYNCED) {
            Text(stringResource(R.string.transferred_at, Fmt.dateTime(day.syncedAtMs)), style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(spacing.xl))
    }
}

@Composable
private fun ExerciseCard(ex: LedgerExercise, endurance: Boolean, debugMode: Boolean) {
    val spacing = MaterialTheme.spacing
    val scheme = MaterialTheme.colorScheme
    SectionCard(color = scheme.surfaceContainerHigh) {
        Column(Modifier.padding(horizontal = spacing.lg, vertical = spacing.md), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
            // One stretch on a machine reads better as a list of values than as "set 1"
            val single = ex.sets.singleOrNull()?.takeIf { endurance }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(ex.name ?: stringResource(R.string.exercise_fallback, ex.exerciseId), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (single != null) Text(Fmt.time(single.time), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
            ex.sets.forEachIndexed { i, s ->
                if (single != null) {
                    if (s.count != null) ValueRow(stringResource(if (s.trainingUnit == 0) R.string.metric_repetitions else R.string.metric_duration), countText(s))
                    s.value?.let { ValueRow(stringResource(unitLabel(s.unit)), "${Fmt.num(it)} ${s.unit}") }
                } else Row {
                    Text(stringResource(R.string.set_n, i + 1), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(64.dp),
                        color = scheme.onSurfaceVariant)
                    val count = countText(s) + if (s.trainingUnit == 0) " ×" else " ·"
                    Text("$count ${Fmt.num(s.value)} ${s.unit}", style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    Text(Fmt.time(s.time), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
                if (debugMode) Mono("id=${s.id} execution_date=${s.rawExecutionDate} last_change=${s.rawLastChange} round=${s.rawRound}")
            }
            ex.metrics.forEach { m ->
                val label = metricLabel(m.kind)?.let { stringResource(it) } ?: m.name.orEmpty()
                val unit = m.unit.ifEmpty { if (m.kind == MetricKind.ENERGY) "kcal" else "" }
                fun text(v: Double) = "${metricNumber(m.kind, v)} $unit".trim()
                val max = m.max?.let { stringResource(R.string.metric_max, text(it)) }
                val main = m.total ?: m.avg
                if (main != null) ValueRow(label, text(main), max) else if (max != null) ValueRow(label, max)
            }
        }
    }
}

/** Repetitions or a duration, as the service counts. */
@Composable
private fun countText(s: LedgerSet): String {
    val count = s.count ?: return "?"
    return when (s.trainingUnit) {
        1 -> "$count s"
        2 -> pluralStringResource(R.plurals.minutes_short, count, count)
        3 -> "$count h"
        else -> "$count"
    }
}

/** What the value of an endurance set is, by its unit. */
@StringRes
private fun unitLabel(unit: String): Int = when (unit) {
    "bpm" -> R.string.metric_heart_rate
    "W" -> R.string.metric_power
    "km/h" -> R.string.metric_speed
    "km" -> R.string.metric_distance
    else -> R.string.metric_value
}

@Composable
private fun ValueRow(label: String, value: String, extra: String? = null) {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Column(horizontalAlignment = Alignment.End) {
            Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            if (extra != null) Text(extra, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Mono(text: String) = Text(text, style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
    color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun CaloriesDetail(c: LedgerCalories, debugMode: Boolean) {
    val spacing = MaterialTheme.spacing
    val scheme = MaterialTheme.colorScheme
    SectionTitle(stringResource(R.string.calories_title))
    SectionCard(color = scheme.tertiaryContainer) {
        Column(Modifier.padding(horizontal = spacing.lg, vertical = spacing.md), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
            Text(stringResource(R.string.kcal_active, Fmt.num(c.kcal)), style = MaterialTheme.typography.titleMedium, color = scheme.onTertiaryContainer)
            Text(
                stringResource(R.string.kcal_formula, Fmt.num(c.met), Fmt.num(c.weight.kg),
                    c.minutes.toInt().let { pluralStringResource(R.plurals.minutes_short, it, it) },
                    Fmt.dateTime(c.weight.measuredAtMs)),
                style = MaterialTheme.typography.bodySmall, color = scheme.onTertiaryContainer,
            )
            if (debugMode) Mono("clientRecordId=${c.clientRecordId} source=${c.weight.source}")
        }
    }
}

/** How the workout arrived in Health Connect: one block per session, then what found no place there. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StoredCard(day: LedgerDay, debugMode: Boolean, expanded: Boolean) {
    val spacing = MaterialTheme.spacing
    val n = day.sessions.size
    ExpandableCard(stringResource(R.string.in_hc_title), sub = pluralStringResource(R.plurals.sessions_count, n, n), initiallyExpanded = expanded) {
        day.sessions.forEachIndexed { i, hc ->
            if (i > 0) HorizontalDivider()
            Text(stringResource(R.string.session_line, exerciseTypeLabel(hc.type),
                    stringResource(R.string.time_range, Fmt.time(hc.start), Fmt.time(hc.end)),
                    Fmt.minutes(hc.start, hc.end).toInt().let { pluralStringResource(R.plurals.minutes_short, it, it) }),
                style = MaterialTheme.typography.titleSmall)
            val contents = listOfNotNull(
                if (hc.segments.isEmpty()) null else pluralStringResource(R.plurals.segments_with_reps, hc.segments.size, hc.segments.size),
                if (hc.distanceMeters > 0) stringResource(R.string.distance_km, Fmt.num(hc.distanceMeters / 1000)) else null,
            )
            if (contents.isNotEmpty()) Text(contents.joinToString(", "), style = MaterialTheme.typography.bodyMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                hc.segments.groupingBy { it.segmentType }.eachCount().forEach { (type, count) ->
                    Pill("${segmentLabel(type)} × $count", MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
                }
            }
            hc.notes?.let {
                Text(stringResource(R.string.notes), style = MaterialTheme.typography.labelMedium)
                Text(it, style = MaterialTheme.typography.bodySmall)
            }
            if (debugMode) {
                Text(stringResource(R.string.records_dev), style = MaterialTheme.typography.labelMedium)
                KeyValue("clientRecordId", hc.clientRecordId, mono = true)
                KeyValue("clientRecordVersion", hc.clientRecordVersion.toString(), mono = true)
                KeyValue(stringResource(R.string.distance_records), hc.distanceRecordIds.joinToString().ifEmpty { stringResource(R.string.none) }, mono = true)
                hc.segments.forEach {
                    KeyValue(segmentLabel(it.segmentType), stringResource(R.string.time_range, Fmt.time(it.start), Fmt.time(it.end)) +
                        ", " + pluralStringResource(R.plurals.reps_count, it.repetitions, it.repetitions), mono = true)
                }
            }
        }
        if (day.issues.isNotEmpty()) {
            HorizontalDivider()
            Text(stringResource(R.string.not_representable), style = MaterialTheme.typography.titleSmall)
            day.issues.forEach {
                Row { Text("•  ", color = MaterialTheme.colorScheme.onSurfaceVariant); Text(issueText(it), style = MaterialTheme.typography.bodySmall) }
            }
        }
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
