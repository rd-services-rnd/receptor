package app.receptor.runtime

import android.util.Log
import receptor.core.runOrLetRecorderHandleFailure

object RuntimeLog {
    private const val TAG = "ReceptorRuntime"

    fun recordFailure(message: String) { Log.w(TAG, message) }

    fun recordEvent(message: String) { Log.i(TAG, message) }

    inline fun runOrLetRecorderHandleFailure(message: String, block: () -> Unit) {
        (RuntimeLog::recordFailure).runOrLetRecorderHandleFailure(message, block)
    }
}
