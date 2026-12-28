package app.receptor.module.screen

import android.util.Log

internal object ScreenLog {
    private const val TAG = "ReceptorScreen"

    fun recordFailure(message: String) { Log.w(TAG, message) }
}
