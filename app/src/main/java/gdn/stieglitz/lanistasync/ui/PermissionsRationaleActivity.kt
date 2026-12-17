package gdn.stieglitz.lanistasync.ui

import androidx.compose.ui.res.stringResource
import gdn.stieglitz.lanistasync.R
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Privacy notice that Health Connect shows when the user taps "privacy policy". */
class PermissionsRationaleActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme {
                Column(Modifier.safeDrawingPadding().padding(20.dp)) {
                    Text(stringResource(R.string.privacy_title), style = MaterialTheme.typography.headlineSmall)
                    Text(
                        stringResource(R.string.privacy_text, stringResource(R.string.app_name)),
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
            }
        }
    }
}
