package app.receptor.sandbox

import android.util.Log
import app.receptor.shellkit.ShellLog

object SandboxLog : ShellLog {
    private const val TAG = "ReceptorSandbox"

    override fun recordFailure(message: String) { Log.w(TAG, message) }

    override fun recordEvent(message: String) { Log.i(TAG, message) }
}
