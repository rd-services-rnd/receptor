package app.receptor.broker.gallery

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import app.receptor.broker.approval.LocalPhoneDate
import app.receptor.broker.ui.BrokerTheme
import app.receptor.uikit.page.LocalSpinnerProgress
import java.time.LocalDate

class GalleryActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val page = GalleryPages.get(requireNotNull(intent.getStringExtra(EXTRA_PAGE)) { "No gallery page was named" })
        setContent {
            CompositionLocalProvider(LocalPhoneDate provides LocalDate.of(2026, 12, 15), LocalSpinnerProgress provides 0f) {
                BrokerTheme { page.Content() }
            }
        }
    }

    companion object {
        const val EXTRA_PAGE = "page"
    }
}
