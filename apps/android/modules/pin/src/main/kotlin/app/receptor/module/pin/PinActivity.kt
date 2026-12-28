package app.receptor.module.pin

import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.receptor.uikit.theme.ReceptorTheme
import app.receptor.uikit.touch.CoveredTouches
import receptor.core.modules.pin.PinEntryPage
import receptor.core.modules.pin.PinTarget

class PinActivity : ComponentActivity() {
    private val touches = CoveredTouches()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        window.decorView.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        enableEdgeToEdge()
        val store = PinStore(this)
        val isFromReceptor = isOpenedFromReceptor()
        val goBackToReceptor = if (isFromReceptor) ::finish else null
        val lockScreenOnly = PinEntryPage.isLockScreen(isFromReceptor, intent.getStringExtra(PinEntryPage.EXTRA)) && store.hasRoomFor(PinTarget.LOCK_SCREEN)
        val start = if (lockScreenOnly) PinStart.LOCK_SCREEN else PinStart.LIST
        setContent {
            ReceptorTheme(PinLog::recordFailure) { PinPages(store, touches, goBackToReceptor, start) }
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean = touches.shouldIgnore(event) || super.dispatchTouchEvent(event)

    private fun isOpenedFromReceptor(): Boolean = intent.component?.className == RECEPTOR_ALIAS

    private companion object {
        const val RECEPTOR_ALIAS = "app.receptor.module.pin.PinSettingsActivity"
    }
}
