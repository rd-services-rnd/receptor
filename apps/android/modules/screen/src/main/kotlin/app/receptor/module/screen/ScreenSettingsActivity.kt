package app.receptor.module.screen

import android.content.Intent
import android.os.Bundle
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.receptor.module.screen.avoid.AvoidPages
import app.receptor.uikit.theme.ReceptorTheme
import app.receptor.uikit.touch.CoveredTouches

class ScreenSettingsActivity : ComponentActivity() {
    private val touches = CoveredTouches()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val isReturning = savedInstanceState != null
        if (!isReturning && !shouldShowPicker(intent.action, ScreenProtection.findReadable(this))) {
            finish()
            return
        }
        enableEdgeToEdge()
        setContent {
            ReceptorTheme(ScreenLog::recordFailure) { AvoidPages(this, touches) }
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean = touches.shouldIgnore(event) || super.dispatchTouchEvent(event)
}

internal fun shouldShowPicker(action: String?, saved: Set<String>?) = action != Intent.ACTION_MAIN || saved == null
