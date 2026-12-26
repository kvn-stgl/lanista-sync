package gdn.stieglitz.lanistasync.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import gdn.stieglitz.lanistasync.R
import gdn.stieglitz.lanistasync.data.Ledger
import gdn.stieglitz.lanistasync.ui.theme.spacing

/** What a sync would transfer, straight from the services; opened from the settings. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PreviewSheet(vm: MainViewModel, onDismiss: () -> Unit) {
    val preview by vm.preview.collectAsStateWithLifecycle()
    val debugMode by vm.debugMode.collectAsStateWithLifecycle()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))) {
        PreviewContent(preview, debugMode, onRun = vm::runPreview, onClear = vm::clearPreview)
    }
}

@Composable
fun PreviewContent(preview: PreviewState, debugMode: Boolean, onRun: () -> Unit, onClear: () -> Unit) {
    val spacing = MaterialTheme.spacing
    val ledger = (preview as? PreviewState.Ready)?.ledger ?: Ledger()
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    LazyColumn(
        Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = spacing.lg, end = spacing.lg, bottom = spacing.xl),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        item(key = "header") { PreviewHeader(preview, onRun, onClear) }
        workouts(ledger.days.values, inSheet = true) { selected = it.id }
        weights(ledger.weights.values, inSheet = true)
    }
    selected?.let { ledger.days[it] }?.let { DayDetailSheet(it, debugMode) { selected = null } }
}

@Composable
private fun PreviewHeader(preview: PreviewState, onRun: () -> Unit, onClear: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(MaterialTheme.spacing.lg).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.sm)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Search, null)
                Spacer(Modifier.width(MaterialTheme.spacing.sm))
                Text(stringResource(R.string.preview_title), style = MaterialTheme.typography.titleMedium)
            }
            Text(
                stringResource(R.string.preview_text),
                style = MaterialTheme.typography.bodyMedium,
            )
            when (preview) {
                PreviewState.Loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.padding(end = MaterialTheme.spacing.md))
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
