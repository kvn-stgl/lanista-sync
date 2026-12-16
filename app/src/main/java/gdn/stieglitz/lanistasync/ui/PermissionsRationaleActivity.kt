package gdn.stieglitz.lanistasync.ui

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

/** Datenschutzhinweis, den Health Connect beim Antippen von "Datenschutzerklärung" anzeigt. */
class PermissionsRationaleActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme {
                Column(Modifier.safeDrawingPadding().padding(20.dp)) {
                    Text("Datenschutz", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "Lanista Sync überträgt deine eigenen Trainingseinträge und Gewichtswerte aus deinem " +
                            "Lanista-Konto nach Health Connect. Die App schreibt nur, sie liest keine Gesundheitsdaten. " +
                            "Es werden keine Daten an Dritte gesendet; die einzige Gegenstelle ist der Lanista-Server " +
                            "(mobile.lanista-training.com), bei dem du dich selbst anmeldest.",
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
            }
        }
    }
}
