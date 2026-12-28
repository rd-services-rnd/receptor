package app.receptor.broker

import android.util.Log
import receptor.core.catchAndRecordFailure
import receptor.core.catchAndRecordFailureRethrowingCancellation

object BrokerLog {
    private const val TAG = "ReceptorBroker"

    fun recordFailure(message: String) { Log.w(TAG, message) }

    fun recordEvent(message: String) { Log.i(TAG, message) }

    inline fun <T> catchAndRecordFailure(message: String, block: () -> T): Result<T> =
        (BrokerLog::recordFailure).catchAndRecordFailure(message, BrokerLog::recordEvent, ::isExpectedFailure, block)

    inline fun <T> catchAndRecordFailureRethrowingCancellation(message: String, block: () -> T): Result<T> =
        (BrokerLog::recordFailure).catchAndRecordFailureRethrowingCancellation(message, BrokerLog::recordEvent, ::isExpectedFailure, block)

    fun isExpectedFailure(failure: Throwable): Boolean =
        failure is android.content.pm.PackageManager.NameNotFoundException || failure is SecurityException || failure is android.content.ActivityNotFoundException

    inline fun runOrLetRecorderHandleFailure(message: String, block: () -> Unit) {
        catchAndRecordFailure(message, block)
    }
}
