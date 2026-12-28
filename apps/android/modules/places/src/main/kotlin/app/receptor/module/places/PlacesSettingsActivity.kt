package app.receptor.module.places

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.receptor.module.places.access.PlacesPages
import app.receptor.uikit.theme.ReceptorTheme

class PlacesSettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { ReceptorTheme(PlacesLog::recordFailure) { PlacesPages(onLeave = ::finish) } }
    }
}
