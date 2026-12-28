package app.receptor.module.sms

import android.util.Log

internal object TextsLog {
    fun recordFailure(event: String) {
        Log.w("ReceptorTexts", event)
    }
}
