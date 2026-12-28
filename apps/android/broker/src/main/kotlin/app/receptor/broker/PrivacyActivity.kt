package app.receptor.broker

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.receptor.broker.ui.BrokerTheme
import app.receptor.broker.ui.screens.settings.HealthPrivacyPage

class PrivacyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { BrokerTheme { HealthPrivacyPage(onClose = ::finish) } }
    }
}
