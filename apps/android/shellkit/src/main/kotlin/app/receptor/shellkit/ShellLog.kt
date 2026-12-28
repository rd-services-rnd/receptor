package app.receptor.shellkit

import receptor.core.catchAndRecordFailure

interface ShellLog {
    fun recordFailure(message: String)

    fun recordEvent(message: String)

    fun isExpectedFailure(failure: Throwable): Boolean =
        failure is android.content.pm.PackageManager.NameNotFoundException || failure is SecurityException || failure is android.content.ActivityNotFoundException
}

inline fun ShellLog.runOrLetRecorderHandleFailure(message: String, block: () -> Unit) {
    (::recordFailure).catchAndRecordFailure(message, ::recordEvent, ::isExpectedFailure, block)
}
