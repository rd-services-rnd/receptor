package app.receptor.module.pin

import android.util.Log

internal object PinLog {
    fun recordFailure(event: String) {
        Log.w("ReceptorPin", event)
    }
}
