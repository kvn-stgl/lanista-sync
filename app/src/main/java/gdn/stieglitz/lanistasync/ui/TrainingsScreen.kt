package gdn.stieglitz.lanistasync.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import gdn.stieglitz.lanistasync.R
import gdn.stieglitz.lanistasync.data.DuplicateChoice
import gdn.stieglitz.lanistasync.data.Ledger
import gdn.stieglitz.lanistasync.data.LedgerDay
import gdn.stieglitz.lanistasync.data.LedgerStatus
import gdn.stieglitz.lanistasync.data.LedgerWeight
import gdn.stieglitz.lanistasync.ui.theme.spacing

@Composable
fun TrainingsScreen(vm: MainViewModel) {
    val ledger by vm.ledger.collectAsStateWithLifecycle()
    val debugMode by vm.debugMode.collectAsStateWithLifecycle()
    val choices by vm.duplicateChoices.collectAsStateWithLifecycle()
    val services by vm.services.collectAsStateWithLifecycle()
    TrainingsContent(ledger, debugMode,
        duplicateOf = { duplicateUi(it, ledger, choices, services.orEmpty().connected()) }, onDuplicateChoice = vm::setDuplicateChoice)
}

/** Everything that was transferred; [initialFilter] null shows strength and endurance. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrainingsContent(
    ledger: Ledger,
    debugMode: Boolean,
    initialFilter: WorkoutKind? = null,
    duplicateOf: (LedgerDay) -> DuplicateUi? = { null },
    onDuplicateChoice: (id: String, DuplicateChoice) -> Unit = { _, _ -> },
) {
    val spacing = MaterialTheme.spacing
    var filter by rememberSaveable { mutableStateOf(initialFilter) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    // A choice between kinds only helps if there are both
    val bothKinds = remember(ledger) { ledger.days.values.flatMap { it.kinds }.toSet().size > 1 }
    val shown = if (bothKinds) filter else null

    Column(Modifier.fillMaxSize()) {
        if (bothKinds) SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = spacing.lg, vertical = spacing.sm)) {
            val options = listOf(null to R.string.filter_all, WorkoutKind.STRENGTH to R.string.filter_strength, WorkoutKind.ENDURANCE to R.string.type_endurance)
            options.forEachIndexed { i, (kind, label) ->
                SegmentedButton(selected = filter == kind, onClick = { filter = kind }, shape = SegmentedButtonDefaults.itemShape(i, options.size)) {
                    Text(stringResource(label), maxLines = 1)
                }
            }
        }
        LazyColumn(
            contentPadding = PaddingValues(start = spacing.lg, end = spacing.lg, bottom = spacing.xl),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            if (ledger.days.isEmpty()) item { EmptyState(R.drawable.avd_empty, stringResource(R.string.empty_trainings)) }
            workouts(ledger.days.values.filter { shown == null || shown in it.kinds }) { selected = it.id }
            if (shown == null) weights(ledger.weights.values)
        }
    }

    selected?.let { ledger.days[it] }?.let {
        DayDetailSheet(it, debugMode, duplicateOf(it), onDuplicateChoice) { selected = null }
    }
}

/** Newest first, under their month and day. In a bottom sheet the background is another one. */
@OptIn(ExperimentalMaterial3Api::class)
internal fun LazyListScope.workouts(days: Collection<LedgerDay>, inSheet: Boolean = false, onOpen: (LedgerDay) -> Unit) {
    days.sortedByDescending { it.sortKey }.groupBy { it.day.take(7) }.forEach { (month, inMonth) ->
        // Month header stays at the top while its days scroll by
        stickyHeader(key = "m-$month") {
            Surface(Modifier.fillMaxWidth(), color = if (inSheet) BottomSheetDefaults.ContainerColor else MaterialTheme.colorScheme.surface) { SectionTitle(Fmt.month(inMonth.first().day)) }
        }
        inMonth.groupBy { it.day }.forEach { (day, workouts) ->
            item(key = "h-$day") {
                Text(Fmt.dayShort(day), style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.animateItem().padding(top = MaterialTheme.spacing.sm).semantics { heading() })
            }
            items(workouts, key = { "d-${it.id}" }) { d -> WorkoutCard(d, Modifier.animateItem(), color = cardColor(inSheet)) { onOpen(d) } }
        }
    }
}

@Composable
private fun cardColor(inSheet: Boolean) =
    if (inSheet) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerLow

internal fun LazyListScope.weights(weights: Collection<LedgerWeight>, inSheet: Boolean = false) {
    if (weights.isEmpty()) return
    item(key = "weights") { SectionTitle(stringResource(R.string.stat_body_weight)) }
    items(weights.sortedByDescending { it.date }, key = { "w-${it.ledgerId}" }) { w ->
        SectionCard(Modifier.animateItem(), cardColor(inSheet)) {
            CardListItem(
                content = { Text("${Fmt.num(w.kg)} kg") },
                supportingContent = { Text(Fmt.dayLong(w.date)) },
                trailingContent = if (w.status == LedgerStatus.SYNCED) null else { { StatusPill(w.status) } },
            )
        }
    }
}
