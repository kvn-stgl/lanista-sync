package gdn.stieglitz.lanistasync.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import gdn.stieglitz.lanistasync.R
import gdn.stieglitz.lanistasync.sync.HealthConnectGateway
import gdn.stieglitz.lanistasync.ui.theme.spacing
import kotlinx.coroutines.launch

/** First-run guide after the first login: what the app does, permissions, first sync. */
@Composable
fun OnboardingScreen(vm: MainViewModel) {
    val availability by vm.availability.collectAsStateWithLifecycle()
    val permissionsOk by vm.permissionsOk.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshHealth() }
    val launcher = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { vm.refreshHealth() }
    OnboardingContent(
        availability = availability,
        permissionsOk = permissionsOk,
        onGrantPermissions = { launcher.launch(HealthConnectGateway.PERMISSIONS) },
        onFinish = vm::finishOnboarding,
    )
}

private data class Page(@DrawableRes val art: Int, @StringRes val title: Int, @StringRes val text: Int)

private val pages = listOf(
    Page(R.drawable.avd_connect, R.string.onboarding_welcome_title, R.string.onboarding_welcome_text),
    Page(R.drawable.avd_health, R.string.onboarding_hc_title, R.string.onboarding_hc_text),
    Page(R.drawable.avd_success, R.string.onboarding_ready_title, R.string.onboarding_ready_text),
)

@Composable
fun OnboardingContent(
    availability: HealthConnectGateway.Availability,
    permissionsOk: Boolean,
    onGrantPermissions: () -> Unit,
    onFinish: (startSync: Boolean) -> Unit,
    initialPage: Int = 0,
) {
    val spacing = MaterialTheme.spacing
    val pager = rememberPagerState(initialPage) { pages.size }
    val scope = rememberCoroutineScope()
    val ready = availability == HealthConnectGateway.Availability.AVAILABLE && permissionsOk

    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(spacing.xl)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { onFinish(false) }) { Text(stringResource(R.string.onboarding_skip)) }
        }
        HorizontalPager(pager, Modifier.weight(1f)) { i ->
            val page = pages[i]
            Column(
                Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(spacing.lg, Alignment.CenterVertically),
            ) {
                // Only the visible page animates, and it starts again when the page comes back
                // Takes the room that is left, so text and buttons still fit on small screens
                AnimatedIllustration(
                    page.art, Modifier.weight(1f, fill = false).widthIn(max = 320.dp).fillMaxWidth(),
                    loop = i != 2, playKey = pager.currentPage == i,
                )
                Text(stringResource(page.title), style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
                Text(
                    // The welcome text names the app
                    if (i == 0) stringResource(page.text, stringResource(R.string.app_name)) else stringResource(page.text),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                if (i == 1) HealthConnectStep(availability, permissionsOk, onGrantPermissions)
            }
        }
        PageDots(pager.currentPage, pages.size, Modifier.align(Alignment.CenterHorizontally).padding(vertical = spacing.lg))
        val last = pager.currentPage == pages.lastIndex
        AnimatedContent(last, transitionSpec = Motion.swapUp(), label = "onboardingButton") { isLast ->
            Button(
                onClick = {
                    if (isLast) onFinish(ready)
                    else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
                },
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) {
                Text(
                    stringResource(
                        when {
                            !isLast -> R.string.onboarding_next
                            ready -> R.string.onboarding_first_sync
                            else -> R.string.onboarding_done
                        },
                    ),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
    }
}

@Composable
private fun HealthConnectStep(availability: HealthConnectGateway.Availability, permissionsOk: Boolean, onGrant: () -> Unit) {
    when {
        availability != HealthConnectGateway.Availability.AVAILABLE ->
            Text(
                stringResource(if (availability == HealthConnectGateway.Availability.UNAVAILABLE) R.string.hc_unavailable else R.string.hc_update_required),
                color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center,
            )
        permissionsOk -> Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.size(MaterialTheme.spacing.sm))
            Text(stringResource(R.string.onboarding_hc_granted), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        }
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
