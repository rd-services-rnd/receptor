package app.receptor.broker

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import android.util.Log

class DbUpgradeInstrumentation : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        val result = Bundle()
        val resultCode = try {
            DbUpgradeChecks.verify(this)
            result.putString("stream", "Database upgrade checks passed\n")
            Activity.RESULT_OK
        } catch (failure: Throwable) {
            Log.e("ReceptorUpgradeTest", "Database upgrade check failed", failure)
            result.putString("stream", "Database upgrade check failed: ${failure.javaClass.simpleName}: ${failure.message}\n")
            Activity.RESULT_CANCELED
        }
        finish(resultCode, result)
    }
}
