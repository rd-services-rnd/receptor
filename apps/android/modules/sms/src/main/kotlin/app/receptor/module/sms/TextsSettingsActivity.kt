package app.receptor.module.sms

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.receptor.module.sms.access.TextsPages
import app.receptor.uikit.theme.ReceptorTheme

class TextsSettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { ReceptorTheme(TextsLog::recordFailure) { TextsPages(onLeave = ::finish) } }
    }
}
