package app.receptor.runtime

import android.Manifest
import android.app.Activity
import android.app.Instrumentation
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import java.util.concurrent.CopyOnWriteArrayList
import receptor.core.android.PermissionInput

class PermissionInstrumentation : Instrumentation() {
    private val settings by lazy { SettingsMonitor(ComponentName(context, Activity::class.java)) }

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        addMonitor(settings)
        val result = Bundle()
        val resultCode = try {
            checkFailureStaysOnScreen()
            checkOpenSettingsAreWaitedFor()
            result.putString("stream", "permission page checks passed\n")
            Activity.RESULT_OK
        } catch (failure: Exception) {
            Log.e("ReceptorBoundaryTest", "permission page checks failed", failure)
            result.putString("stream", "${failure.message}\n")
            Activity.RESULT_CANCELED
        }
        finish(resultCode, result)
    }

    private fun checkFailureStaysOnScreen() {
        settings.canOpen = false
        val page = openRefusedPermissionPage()
        waitUntil("a refusal opens the app's own Settings page") { settings.opened == listOf(APP_INFO) }
        check(!page.isFinishing) { "the page closed after the Settings page failed" }

        settings.opened.clear()
        press(R.string.runtime_try_again)
        waitUntil("Try again asks again") { settings.opened == listOf(APP_INFO) }

        press(R.string.runtime_close)
        waitUntil("Close ends the page") { page.isFinishing }
    }

    private fun checkOpenSettingsAreWaitedFor() {
        settings.canOpen = true
        settings.opened.clear()
        val page = openRefusedPermissionPage()
        waitUntil("a refusal opens the app's own Settings page") { settings.opened == listOf(APP_INFO) }
        waitUntil("the opened page is in front") { !page.hasWindowFocus() }
        check(!page.isFinishing) { "the page closed while the opened page was in front" }
        page.finishActivity(PermissionActivity.REQUEST_SETTINGS)
        waitUntil("Coming back ends the page") { page.isFinishing }
    }

    private fun openRefusedPermissionPage(): Activity {
        val intent = Intent(targetContext, PermissionActivity::class.java)
            .putExtra(PermissionInput.EXTRA_PERMISSIONS, arrayOf(UNDECLARED_PERMISSION))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return startActivitySync(intent)
    }

    private fun press(label: Int) {
        val text = targetContext.getString(label)
        waitUntil("$text is pressed") { findButton(text)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true }
    }

    private fun findButton(text: String): AccessibilityNodeInfo? =
        uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText(text)?.firstOrNull { it.isClickable }

    private fun waitUntil(expectation: String, isMet: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + TIMEOUT_MS
        while (!isMet()) {
            check(SystemClock.uptimeMillis() < deadline) { "$expectation: not within $TIMEOUT_MS ms" }
            SystemClock.sleep(POLL_MS)
        }
    }

    private class SettingsMonitor(private val standInPage: ComponentName) : ActivityMonitor() {
        var canOpen = true
        val opened = CopyOnWriteArrayList<String>()

        override fun onStartActivity(intent: Intent): ActivityResult? {
            val action = intent.action?.takeIf { it == APP_INFO } ?: return null
            opened += action
            if (!canOpen) throw ActivityNotFoundException()
            intent.component = standInPage
            return null
        }
    }

    private companion object {
        const val UNDECLARED_PERMISSION = Manifest.permission.CAMERA
        const val APP_INFO = Settings.ACTION_APPLICATION_DETAILS_SETTINGS
        const val TIMEOUT_MS = 10_000L
        const val POLL_MS = 100L
    }
}
