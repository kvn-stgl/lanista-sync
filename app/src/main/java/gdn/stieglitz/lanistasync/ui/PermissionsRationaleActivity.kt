package gdn.stieglitz.lanistasync.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import gdn.stieglitz.lanistasync.R
import gdn.stieglitz.lanistasync.container
import gdn.stieglitz.lanistasync.data.Appearance
import gdn.stieglitz.lanistasync.ui.theme.LanistaSyncTheme
import gdn.stieglitz.lanistasync.ui.theme.spacing

/** Privacy notice that Health Connect shows when the user taps "privacy policy". */
class PermissionsRationaleActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val appearanceFlow = container.store.appearance
        setContent {
            val appearance = appearanceFlow.collectAsState(initial = Appearance()).value
            LanistaSyncTheme(mode = appearance.mode, dynamicColor = appearance.dynamicColor) {
                // Surface: text colour and background both come from the scheme, in light and dark
                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.verticalScroll(rememberScrollState()).safeDrawingPadding()
                            .padding(MaterialTheme.spacing.screen),
                    ) {
                        Text(stringResource(R.string.privacy_title), style = MaterialTheme.typography.headlineSmall)
                        Text(
                            stringResource(R.string.privacy_text, stringResource(R.string.app_name)),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(top = MaterialTheme.spacing.md),
                        )
                    }
                }
            }
        }
    }
}
