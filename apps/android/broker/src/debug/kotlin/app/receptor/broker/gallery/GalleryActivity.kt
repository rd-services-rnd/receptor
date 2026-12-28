package app.receptor.broker.gallery

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.receptor.broker.ui.BrokerTheme

class GalleryActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val page = GalleryPages.get(requireNotNull(intent.getStringExtra(EXTRA_PAGE)) { "No gallery page was named" })
        setContent { BrokerTheme { page.Content() } }
    }

    companion object {
        const val EXTRA_PAGE = "page"
    }
}
