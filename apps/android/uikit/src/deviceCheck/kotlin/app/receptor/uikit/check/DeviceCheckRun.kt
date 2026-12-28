package app.receptor.uikit.check

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import android.util.Log

class DeviceCheckRun(private val instrumentation: Instrumentation) {
    private val failures = mutableListOf<String>()
    private var passedCount = 0

    inline fun check(name: String, verify: () -> Unit) {
        try {
            verify()
            recordPass()
        } catch (failure: Exception) {
            recordFailure(name, failure)
        }
    }

    fun recordPass() {
        passedCount++
    }

    fun recordFailure(name: String, failure: Exception) {
        Log.e("ReceptorBoundaryTest", "$name failed", failure)
        failures += "$name: ${failure.javaClass.simpleName}: ${failure.message}"
    }

    fun finish() {
        val result = Bundle()
        val summary = "$passedCount passed, ${failures.size} failed\n"
        result.putString("stream", summary + failures.joinToString("") { "$it\n" })
        instrumentation.finish(if (failures.isEmpty()) Activity.RESULT_OK else Activity.RESULT_CANCELED, result)
    }
}
