package app.receptor.broker

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.ContextWrapper
import android.os.Bundle
import android.util.Log
import app.receptor.androidkit.HostedStore
import receptor.core.gateway.HostedEnrolment

class HostedStoreInstrumentation : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        val result = Bundle()
        val name = "boundary-hosted"
        targetContext.deleteSharedPreferences(name)
        val prefs = targetContext.getSharedPreferences(name, Context.MODE_PRIVATE)
        val context = object : ContextWrapper(targetContext) {
            override fun getSharedPreferences(ignored: String, mode: Int) = prefs
        }
        val resultCode = try {
            val store = HostedStore(context)
            check(store.load() == null)
            for (key in listOf("control", "id", "secret", "host")) {
                prefs.edit().putString(key, "").commit()
                val expected = if (key == "host") HostedEnrolment("", "", "", "") else null
                check(store.load() == expected)
            }
            val cases = listOf(
                HostedEnrolment("", "", "", ""),
                HostedEnrolment(" arbitrary ", "unknown", "synthetic-value", "future-host"),
            )
            for (enrolment in cases) {
                store.save(enrolment)
                val stored = prefs.all.toMap()
                check(store.load() == enrolment)
                check(store.load() == enrolment)
                check(prefs.all == stored)
                check(stored == mapOf("control" to enrolment.control, "id" to enrolment.id, "secret" to enrolment.secret, "host" to enrolment.host))
            }
            prefs.edit().clear().putInt("id", 1).commit()
            check(store.load() == null)
            prefs.edit().putString("control", "control").commit()
            var rejected = false
            try {
                store.load()
            } catch (failure: ClassCastException) {
                rejected = true
            }
            check(rejected)
            store.save(null)
            check(prefs.all.isEmpty())
            check(store.load() == null)
            result.putString("stream", "Hosted store checks passed\n")
            Activity.RESULT_OK
        } catch (failure: Exception) {
            Log.e("ReceptorBoundaryTest", "Hosted store check failed", failure)
            result.putString("stream", "Hosted store check failed: ${failure.javaClass.simpleName}\n")
            Activity.RESULT_CANCELED
        } finally {
            check(targetContext.deleteSharedPreferences(name)) { "Could not remove hosted-preference test data" }
        }
        finish(resultCode, result)
    }
}
