package app.receptor.runtime

import android.app.Application
import android.content.Context
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class RuntimeApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, _ ->
        RuntimeLog.recordFailure("Background task failed")
    })
    internal val egressLeases by lazy { RuntimeEgressLeases(this) }

    companion object {
        fun of(context: Context) = context.applicationContext as RuntimeApp
    }
}
