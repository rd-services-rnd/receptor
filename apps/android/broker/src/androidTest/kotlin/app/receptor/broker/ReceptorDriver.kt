package app.receptor.broker

import android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK
import android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo

internal class ReceptorDriver(private val instrumentation: Instrumentation) {
    private val context: Context get() = instrumentation.targetContext
    private val automation get() = instrumentation.uiAutomation

    fun launch(): MainActivity =
        instrumentation.startActivitySync(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity

    fun close(activity: MainActivity) {
        instrumentation.runOnMainSync(activity::finishAndRemoveTask)
        waitUntil("Receptor did not close") { activity.isDestroyed }
        instrumentation.waitForIdleSync()
    }

    fun open() = context.startActivity(requireNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName)))

    fun leave() {
        automation.performGlobalAction(GLOBAL_ACTION_HOME)
        waitUntil("Receptor is still in front") { findRoot() == null }
        settle()
    }

    fun goBack() {
        settle()
        automation.performGlobalAction(GLOBAL_ACTION_BACK)
    }

    fun settle() = SystemClock.sleep(SETTLE_MS)

    fun tap(text: String) = waitUntil("nothing to tap called $text") {
        findRoot()?.let(::listNodes).orEmpty().firstOrNull { row -> row.isClickable && listNodes(row).any { it.text?.toString() == text } }
            ?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
    }

    fun waitForText(text: String) = waitUntil("$text is not shown") { text in listTexts() }

    fun waitUntil(problem: String, timeoutMs: Long = TIMEOUT_MS, isTrue: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (!isTrue()) {
            check(SystemClock.uptimeMillis() < deadline) { "$problem, the screen says ${listTexts()}" }
            SystemClock.sleep(POLL_MS)
        }
    }

    fun listTexts(): List<String> = findRoot()?.let(::listNodes).orEmpty().mapNotNull { it.text?.toString() }

    fun findRoot(): AccessibilityNodeInfo? {
        automation.clearCache()
        return automation.rootInActiveWindow?.takeIf { it.packageName == context.packageName }
    }

    private fun listNodes(node: AccessibilityNodeInfo): List<AccessibilityNodeInfo> =
        listOf(node) + (0 until node.childCount).mapNotNull(node::getChild).flatMap(::listNodes)

    companion object {
        const val TIMEOUT_MS = 10_000L
        private const val SETTLE_MS = 1_000L
        private const val POLL_MS = 100L
    }
}
