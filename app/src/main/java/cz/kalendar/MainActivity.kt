package cz.kalendar

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import cz.kalendar.data.SyncGuard
import cz.kalendar.ui.KalendarApp
import cz.kalendar.ui.L10n
import cz.kalendar.ui.theme.KalendarTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        L10n.init(this)
        enableEdgeToEdge()
        SyncGuard.schedule(this)
        setContent {
            KalendarTheme {
                KalendarApp()
            }
        }
    }
}
