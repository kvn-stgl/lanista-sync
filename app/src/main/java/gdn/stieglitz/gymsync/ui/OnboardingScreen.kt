package gdn.stieglitz.gymsync.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import gdn.stieglitz.gymsync.R
import gdn.stieglitz.gymsync.data.ServiceState
import gdn.stieglitz.gymsync.data.SourceId
import gdn.stieglitz.gymsync.sync.HealthConnectGateway
import gdn.stieglitz.gymsync.sync.SourcePermissions
import gdn.stieglitz.gymsync.ui.theme.spacing
import kotlinx.coroutines.launch

/** First-run guide: what the app does, each service in turn (all optional), permissions, first sync. */
@Composable
fun OnboardingScreen(vm: MainViewModel) {
    val availability by vm.availability.collectAsStateWithLifecycle()
    val permissionsOk by vm.permissionsOk.collectAsStateWithLifecycle()
    val oldApp by vm.oldApp.collectAsStateWithLifecycle()
    val services = vm.services.collectAsStateWithLifecycle().value.orEmpty()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshHealth() }
    val launcher = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { vm.refreshHealth() }
    OnboardingContent(
        availability = availability,
        permissionsOk = permissionsOk,
        permissionsMissing = services.values.any { it.state == ServiceState.CONNECTED && it.permissionsMissing },
        services = services.mapValues { it.value.state },
        onConnect = rememberServiceLogin(vm, askPermissions = false),
        onGrantPermissions = { launcher.launch(SourcePermissions.requested(services.connected())) },
        onFinish = vm::finishOnboarding,
        oldApp = oldApp,
    )
}

private sealed interface Page {
    data object Welcome : Page
    data class Service(val source: SourceId) : Page
    data object HealthConnect : Page
    data object Ready : Page
}

private val pages: List<Page> = listOf(Page.Welcome) + SourceId.entries.map(Page::Service) + Page.HealthConnect + Page.Ready

@Composable
fun OnboardingContent(
    availability: HealthConnectGateway.Availability,
    permissionsOk: Boolean,
    services: Map<SourceId, ServiceState>,
    onConnect: (SourceId) -> Unit,
    onGrantPermissions: () -> Unit,
    onFinish: (startSync: Boolean) -> Unit,
    initialPage: Int = 0,
    /** Some of the optional data types are not allowed */
    permissionsMissing: Boolean = false,
    /** Lanista Sync is still installed: the guide ends with a warning instead of the first sync */
    oldApp: Boolean = false,
) {
    val spacing = MaterialTheme.spacing
    val pager = rememberPagerState(initialPage) { pages.size }
    val scope = rememberCoroutineScope()
    val connected = services.filterValues { it == ServiceState.CONNECTED }.keys
    val ready = availability == HealthConnectGateway.Availability.AVAILABLE && permissionsOk && connected.isNotEmpty() && !oldApp

    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(spacing.xl)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { onFinish(false) }) { Text(stringResource(R.string.onboarding_skip)) }
        }
        HorizontalPager(pager, Modifier.weight(1f)) { i ->
            val active = pager.currentPage == i
            when (val page = pages[i]) {
                Page.Welcome -> GuidePage(stringResource(R.string.onboarding_welcome_title),
                    stringResource(R.string.onboarding_welcome_text, stringResource(R.string.app_name)),
                    art = { Art(R.drawable.avd_connect, active, loop = true) })
                is Page.Service -> {
                    val name = stringResource(page.source.nameRes)
                    GuidePage(
                        stringResource(R.string.onboarding_service_title, name),
                        stringResource(when (page.source) {
                            SourceId.LANISTA -> R.string.onboarding_lanista_text
                            SourceId.TECHNOGYM -> R.string.onboarding_technogym_text
                        }),
                        art = { ServiceBadge(page.source, 120.dp) },
                    ) {
                        if (page.source in connected) Done(stringResource(R.string.onboarding_service_connected, name))
                        else Button(onClick = { onConnect(page.source) }) { Text(stringResource(R.string.connect_service, name)) }
                    }
                }
                Page.HealthConnect -> GuidePage(stringResource(R.string.onboarding_hc_title),
                    stringResource(if (SourceId.TECHNOGYM in connected) R.string.onboarding_hc_text_technogym else R.string.onboarding_hc_text),
                    art = { Art(R.drawable.avd_health, active, loop = true) }) {
                    HealthConnectStep(availability, permissionsOk, permissionsMissing, onGrantPermissions)
                }
                Page.Ready -> if (oldApp) GuidePage(stringResource(R.string.old_app_title), stringResource(R.string.old_app_text),
                    art = { Art(R.drawable.avd_error, active, loop = false) }) { OldAppStepsButton() }
                else if (connected.isEmpty()) GuidePage(stringResource(R.string.no_service_title),
                    stringResource(R.string.onboarding_no_service_text), art = { Art(R.drawable.avd_empty, active, loop = true) })
                else GuidePage(stringResource(R.string.onboarding_ready_title), stringResource(R.string.onboarding_ready_text),
                    art = { Art(R.drawable.avd_success, active, loop = false) }) {
                    connected.forEach { Done(stringResource(R.string.onboarding_service_connected, stringResource(it.nameRes))) }
                }
            }
        }
        PageDots(pager.currentPage, pages.size, Modifier.align(Alignment.CenterHorizontally).padding(vertical = spacing.lg))
        val page = pages[pager.currentPage]
        val last = page == Page.Ready
        val label = when {
            last && ready -> R.string.onboarding_first_sync
            last -> R.string.onboarding_done
            // Says that a service is optional
            page is Page.Service && page.source !in connected -> R.string.onboarding_without
            else -> R.string.onboarding_next
        }
        val onClick: () -> Unit = {
            if (last) onFinish(ready) else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
        }
        AnimatedContent(label, transitionSpec = Motion.swapUp(), label = "onboardingButton") { text ->
            val modifier = Modifier.fillMaxWidth().height(56.dp)
            val content: @Composable RowScope.() -> Unit = { Text(stringResource(text), style = MaterialTheme.typography.titleMedium) }
            // "Connect" on the page is the main action there
            if (text == R.string.onboarding_without) OutlinedButton(onClick, modifier, content = content) else Button(onClick, modifier, content = content)
        }
    }
}

@Composable
private fun GuidePage(title: String, text: String, art: @Composable ColumnScope.() -> Unit, action: @Composable () -> Unit = {}) {
    Column(
        Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.lg, Alignment.CenterVertically),
    ) {
        art()
        Text(title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        action()
    }
}

/**
 * Only the visible page animates, and it starts again when the page comes back.
 * Takes the room that is left, so text and buttons still fit on small screens.
 */
@Composable
private fun ColumnScope.Art(@DrawableRes art: Int, active: Boolean, loop: Boolean) = AnimatedIllustration(
    art, Modifier.weight(1f, fill = false).widthIn(max = 320.dp).fillMaxWidth(), loop = loop, playKey = active,
)

@Composable
private fun Done(text: String) = Row(verticalAlignment = Alignment.CenterVertically) {
    Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
    Spacer(Modifier.size(MaterialTheme.spacing.sm))
    Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun HealthConnectStep(availability: HealthConnectGateway.Availability, permissionsOk: Boolean, permissionsMissing: Boolean, onGrant: () -> Unit) {
    when {
        availability != HealthConnectGateway.Availability.AVAILABLE ->
            Text(
                stringResource(if (availability == HealthConnectGateway.Availability.UNAVAILABLE) R.string.hc_unavailable else R.string.hc_update_required),
                color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center,
            )
        // A service connected after granting needs more; also reached by leaving some out on purpose
        permissionsOk && permissionsMissing -> {
            Text(stringResource(R.string.onboarding_hc_partial), textAlign = TextAlign.Center)
            Button(onClick = onGrant) { Text(stringResource(R.string.grant_permissions)) }
        }
        permissionsOk -> Done(stringResource(R.string.onboarding_hc_granted))
        else -> Button(onClick = onGrant) { Text(stringResource(R.string.grant_permissions)) }
    }
}

/** Page indicator: the current page is a wider pill. */
@Composable
private fun PageDots(current: Int, count: Int, modifier: Modifier = Modifier) {
    val description = stringResource(R.string.onboarding_page, current + 1, count)
    Row(modifier.semantics { contentDescription = description }, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(count) { i ->
            val selected = i == current
            val width by animateDpAsState(if (selected) 24.dp else 8.dp, label = "dot")
            val color by animateColorAsState(
                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, label = "dotColor",
            )
            Box(Modifier.size(width, 8.dp).clip(CircleShape).background(color))
        }
    }
}
