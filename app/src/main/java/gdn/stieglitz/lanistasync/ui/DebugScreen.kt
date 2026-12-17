package gdn.stieglitz.lanistasync.ui

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import gdn.stieglitz.lanistasync.R
import android.content.Intent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import gdn.stieglitz.lanistasync.data.DebugCategory
import gdn.stieglitz.lanistasync.data.DebugEntry
import gdn.stieglitz.lanistasync.data.LanistaApi
import java.time.Instant

@Composable
fun DebugScreen(vm: MainViewModel) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Column {
        PrimaryTabRow(selectedTabIndex = tab) {
            listOf(stringResource(R.string.debug_log), stringResource(R.string.debug_state), stringResource(R.string.debug_actions)).forEachIndexed { i, t ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) })
            }
        }
        when (tab) {
            0 -> LogTab(vm)
            1 -> StateTab(vm)
            else -> ActionsTab(vm)
        }
    }
}

@Composable
private fun LogTab(vm: MainViewModel) {
    val entries by vm.debugEntries.collectAsStateWithLifecycle()
    val active = remember { mutableStateMapOf<DebugCategory, Boolean>().apply { DebugCategory.entries.forEach { put(it, true) } } }
    var errorsOnly by rememberSaveable { mutableStateOf(false) }
    val shown = entries.asReversed().filter { active[it.category] == true && (!errorsOnly || it.error) }

    Column {
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilterChip(selected = errorsOnly, onClick = { errorsOnly = !errorsOnly }, label = { Text(stringResource(R.string.errors_only)) })
            DebugCategory.entries.forEach { c ->
                FilterChip(selected = active[c] == true, onClick = { active[c] = active[c] != true }, label = { Text(c.name) })
            }
        }
        LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (shown.isEmpty()) item { Text(stringResource(R.string.no_entries), style = MaterialTheme.typography.bodyMedium) }
            items(shown, key = { "${it.atMs}-${it.hashCode()}" }) { LogRow(it) }
        }
    }
}

@Composable
private fun LogRow(e: DebugEntry) {
    var open by remember { mutableStateOf(false) }
    val color = if (e.error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    OutlinedCard(Modifier.fillMaxWidth().animateContentSize().clickable(enabled = e.detail != null) { open = !open }) {
        Column(Modifier.padding(10.dp)) {
            Row {
                Text(Fmt.timeSec(e.atMs), style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(8.dp))
                Text(e.category.name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                if (e.detail != null) {
                    Spacer(Modifier.weight(1f))
                    Text(if (open) "▲" else "▼", style = MaterialTheme.typography.labelSmall)
                }
            }
            Text(e.message, style = MaterialTheme.typography.bodySmall, color = color)
            if (open && e.detail != null) {
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                SelectionContainer {
                    Text(e.detail, style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.horizontalScroll(rememberScrollState()))
                }
            }
        }
    }
}

@Composable
private fun StateTab(vm: MainViewModel) {
    var claims by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var tokenLength by remember { mutableIntStateOf(0) }
    var rawState by remember { mutableStateOf("") }
    val ledger by vm.ledger.collectAsStateWithLifecycle()
    val report by vm.lastReport.collectAsStateWithLifecycle()
    val windowDays by vm.windowDays.collectAsStateWithLifecycle()
    val next by vm.nextAutoSyncMs.collectAsStateWithLifecycle()
    val availability by vm.availability.collectAsStateWithLifecycle()
    val permissionsOk by vm.permissionsOk.collectAsStateWithLifecycle()
    LaunchedEffect(ledger, report) {
        claims = vm.tokenClaims(); tokenLength = vm.tokenLength(); rawState = vm.rawSyncState()
    }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item { SectionTitle(stringResource(R.string.login_section)) }
        item { KeyValue("Token", if (tokenLength > 0) stringResource(R.string.token_present, pluralStringResource(R.plurals.chars_count, tokenLength, tokenLength)) else stringResource(R.string.none)) }
        items(claims.entries.toList()) { (k, v) ->
            val pretty = if (k == "exp" || k == "iat") v.toLongOrNull()?.let { "$v (${Instant.ofEpochSecond(it)})" } ?: v else v
            KeyValue(k, pretty, mono = true)
        }
        item { SectionTitle("Sync") }
        item { KeyValue("Endpoint", LanistaApi.ENDPOINT, mono = true) }
        item { KeyValue(stringResource(R.string.window), daysText(windowDays)) }
        item { KeyValue(stringResource(R.string.next_run_label), next?.let { Fmt.dateTime(it) } ?: stringResource(R.string.not_scheduled)) }
        item { KeyValue("Health Connect", stringResource(R.string.hc_state, availability.toString(),
            stringResource(if (permissionsOk) R.string.perms_ok else R.string.perms_missing))) }
        item {
            KeyValue(stringResource(R.string.last_report), report?.let {
                "${Fmt.dateTime(it.finishedAtEpochMs)}, ${it.outcome}, " +
                    pluralStringResource(R.plurals.requests_count, it.requests, it.requests) + ": " + reportText(it) +
                    (it.detail?.let { d -> "\n$d" } ?: "")
            } ?: stringResource(R.string.none))
        }
        item { KeyValue("Ledger", "v${ledger.version}, " +
            pluralStringResource(R.plurals.days_count, ledger.days.size, ledger.days.size) + ", " +
            pluralStringResource(R.plurals.weight_values_count, ledger.weights.size, ledger.weights.size)) }
        item { SectionTitle(stringResource(R.string.raw_state)) }
        item {
            SelectionContainer {
                Text(rawState, style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace))
            }
        }
    }
}

@Composable
private fun ActionsTab(vm: MainViewModel) {
    val ctx = LocalContext.current
    val running by vm.syncRunning.collectAsStateWithLifecycle()
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.actions_hint),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton(onClick = { vm.runPreview() }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.action_preview)) }
        OutlinedButton(onClick = { vm.syncNow() }, enabled = !running, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.action_sync)) }
        OutlinedButton(onClick = { vm.syncNow(force = true) }, enabled = !running, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.action_force)) }
        OutlinedButton(onClick = { vm.resetSyncState() }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.action_reset)) }
        val subject = stringResource(R.string.share_subject, stringResource(R.string.app_name))
        val chooser = stringResource(R.string.share_chooser)
        OutlinedButton(onClick = {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, subject)
                .putExtra(Intent.EXTRA_TEXT, vm.exportDebugLog())
            ctx.startActivity(Intent.createChooser(send, chooser))
        }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.action_share)) }
        OutlinedButton(onClick = { vm.clearDebugLog() }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.action_clear)) }
    }
}
