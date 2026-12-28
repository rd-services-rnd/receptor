package app.receptor.broker

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.Exit
import receptor.core.cli.Caller
import receptor.core.cli.Io
import receptor.core.cli.StdinLimit
import receptor.core.doctor.Vendor
import receptor.core.files.PathKindResult

class SmokeInstrumentation : Instrumentation() {
    private val checks: List<Pair<String, () -> String>> = listOf(
        "homeRenders" to ::checkHomeRenders,
        "doctorRunsThroughTheCommandRegistry" to ::checkDoctor,
    )

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        val failed = checks.withIndex().count { (i, check) -> !runCheck(i + 1, check.first, check.second) }
        val result = Bundle().apply { putString("stream", "Smoke checks: ${checks.size - failed} of ${checks.size} passed\n") }
        finish(if (failed == 0) Activity.RESULT_OK else Activity.RESULT_CANCELED, result)
    }

    private fun runCheck(current: Int, name: String, check: () -> String): Boolean {
        val status = Bundle().apply {
            putString(REPORT_KEY_IDENTIFIER, RUNNER_ID)
            putString("class", SmokeInstrumentation::class.java.name)
            putString("test", name)
            putInt("numtests", checks.size)
            putInt("current", current)
        }
        sendStatus(STATUS_START, status)
        return try {
            status.putString("stream", check() + "\n")
            sendStatus(STATUS_OK, status)
            true
        } catch (failure: Exception) {
            Log.e("ReceptorSmokeTest", "Smoke check failed", failure)
            status.putString("stack", failure.stackTraceToString())
            sendStatus(STATUS_FAILURE, status)
            false
        }
    }

    private fun checkHomeRenders(): String {
        val intent = Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val activity = startActivitySync(intent)
        waitForIdleSync()
        check(activity is MainActivity && !activity.isFinishing) { "Receptor's main screen did not stay open" }
        val deadline = SystemClock.uptimeMillis() + HOME_TIMEOUT_MS
        while (SystemClock.uptimeMillis() < deadline) {
            val root = uiAutomation.rootInActiveWindow
            if (root?.packageName == targetContext.packageName && hasVisibleText(root)) return "Home rendered on ${Build.MANUFACTURER} ${Build.MODEL}"
            SystemClock.sleep(POLL_MS)
        }
        error("Home showed no text within $HOME_TIMEOUT_MS ms")
    }

    private fun hasVisibleText(root: AccessibilityNodeInfo): Boolean =
        receptor.core.screen.NodeTraversal<AccessibilityNodeInfo>(AccessibilityNodeInfo::getChildCount, AccessibilityNodeInfo::getChild)
            .find(listOf(root)) { it.isVisibleToUser && !it.text.isNullOrBlank() } != null

    private fun checkDoctor(): String = runBlocking {
        val app = targetContext.applicationContext as BrokerApp
        val io = BufferedIo()
        val code = app.commands.dispatch(listOf("doctor", "--json"), Caller("smoke-test", "Smoke test", ""), io)
        check(code == Exit.OK) { "receptor doctor exited $code" }
        val report = Json.parseToJsonElement(io.stdout.toString()).jsonObject
        check(report.getValue("vendor").jsonPrimitive.content == Vendor.toVendor(Build.MANUFACTURER, Build.BRAND).key) { "receptor doctor named the wrong vendor" }
        check(report.getValue("findings").jsonArray.isNotEmpty()) { "receptor doctor found nothing to report" }
        val text = BufferedIo()
        check(app.commands.dispatch(listOf("doctor"), Caller("smoke-test", "Smoke test", ""), text) == Exit.OK)
        text.stdout.toString()
    }

    private class BufferedIo : Io {
        override val clock = receptor.core.Clock { System.currentTimeMillis() }
        val stdout = StringBuilder()
        override val cwd: String? = null
        override val home: String? = null
        override suspend fun out(text: String) { stdout.append(text) }
        override suspend fun err(text: String) = error("Unexpected error output")
        override suspend fun stdin() = byteArrayOf()
        override suspend fun copyStdin(to: java.io.OutputStream, limit: StdinLimit) = 0L
        override suspend fun writeFile(path: String, data: ByteArray): String = error("Unexpected file write")
        override suspend fun readPathKind(path: String): PathKindResult = error("Unexpected path check")
    }

    private companion object {
        const val RUNNER_ID = "AndroidJUnitRunner"
        const val STATUS_START = 1
        const val STATUS_OK = 0
        const val STATUS_FAILURE = -2
        const val HOME_TIMEOUT_MS = 10_000L
        const val POLL_MS = 250L
    }
}
