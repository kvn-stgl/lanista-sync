package gdn.stieglitz.gymsync.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import gdn.stieglitz.gymsync.R
import gdn.stieglitz.gymsync.ui.theme.spacing

private const val URL_MOVING = "https://github.com/kvn-stgl/lanista-sync#moving-from-lanista-sync"

/** Takes the place of the sync status on the overview: nothing is synced while the old app is installed. */
@Composable
fun OldAppCard() {
    val spacing = MaterialTheme.spacing
    val scheme = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.extraLarge, color = scheme.errorContainer) {
        Column(Modifier.padding(spacing.xl).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.md)) {
            Text(stringResource(R.string.old_app_title), style = MaterialTheme.typography.titleLarge, color = scheme.onErrorContainer,
                modifier = Modifier.semantics { heading() })
            Text(stringResource(R.string.old_app_text), color = scheme.onErrorContainer)
            OldAppStepsButton(Modifier.fillMaxWidth())
        }
    }
}

@Composable
fun OldAppStepsButton(modifier: Modifier = Modifier) {
    val uriHandler = LocalUriHandler.current
    val ctx = LocalContext.current
    val noBrowser = stringResource(R.string.no_browser)
    Button(onClick = {
        runCatching { uriHandler.openUri(URL_MOVING) }.onFailure { Toast.makeText(ctx, noBrowser, Toast.LENGTH_SHORT).show() }
    }, modifier = modifier) { Text(stringResource(R.string.old_app_steps)) }
}
