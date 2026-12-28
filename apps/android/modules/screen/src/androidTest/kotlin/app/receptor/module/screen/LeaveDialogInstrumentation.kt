package app.receptor.module.screen

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inspector.WindowInspector
import androidx.activity.compose.setContent
import app.receptor.module.screen.avoid.LeaveDialog
import app.receptor.uikit.R as KitR
import app.receptor.uikit.check.DeviceCheckRun
import app.receptor.uikit.theme.ReceptorTheme
import java.util.concurrent.atomic.AtomicInteger

class LeaveDialogInstrumentation : Instrumentation() {
    private val run = DeviceCheckRun(this)
    private val stays = AtomicInteger()
    private val leaves = AtomicInteger()

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        waitForIdleSync()
        run.check("the dialog keeps its window out of screenshots") {
            withDialog { window ->
                val flags = (window.layoutParams as WindowManager.LayoutParams).flags
                check(flags and WindowManager.LayoutParams.FLAG_SECURE != 0) { "the dialog's window is not secure" }
            }
        }
        run.check("a touch through another app's window does not answer the dialog") {
            withDialog { window ->
                for (covered in listOf(MotionEvent.FLAG_WINDOW_IS_OBSCURED, MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED)) {
                    tapCovered(window, R.string.leave, covered)
                    tapCovered(window, R.string.keep_editing, covered)
                }
                SystemClock.sleep(SETTLE_MS)
                check(stays.get() == 0 && leaves.get() == 0) { "stayed ${stays.get()}, left ${leaves.get()}" }
            }
        }
        run.check("a plain touch answers the dialog once") {
            withDialog { window ->
                tap(window, R.string.leave, flags = 0)
                tap(window, R.string.leave, flags = 0)
                waitUntil("the dialog was not answered") { leaves.get() > 0 }
                SystemClock.sleep(SETTLE_MS)
                check(leaves.get() == 1) { "left ${leaves.get()} times" }
            }
        }
        run.finish()
    }

    private fun withDialog(check: (View) -> Unit) {
        stays.set(0)
        leaves.set(0)
        val intent = Intent(targetContext, ScreenSettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val activity = startActivitySync(intent) as ScreenSettingsActivity
        try {
            runOnMainSync {
                activity.setContent {
                    ReceptorTheme(ScreenLog::recordFailure) {
                        LeaveDialog(isFirst = true, onStay = { stays.incrementAndGet() }, onLeave = { leaves.incrementAndGet() })
                    }
                }
            }
            waitUntil("the dialog did not open") { findText(R.string.leave) != null }
            SystemClock.sleep(SETTLE_MS)
            check(findDialogWindow(activity.window.decorView))
        } finally {
            runOnMainSync(activity::finish)
            waitForIdleSync()
        }
    }

    private fun findDialogWindow(activityWindow: View): View {
        lateinit var windows: List<View>
        runOnMainSync { windows = WindowInspector.getGlobalWindowViews() }
        return windows.last { it !== activityWindow }
    }

    private fun tapCovered(window: View, text: Int, flags: Int) {
        tap(window, text, flags)
        waitUntil("the covered screen notice did not open") { findText(KitR.string.common_screen_covered) != null }
    }

    private fun waitForStillButton(text: Int): Rect {
        var last: Rect? = null
        waitUntil("no button called ${targetContext.getString(text)} stayed still") {
            val before = last
            last = findText(text)?.let { button -> Rect().also(button::getBoundsInScreen) }
            last != null && last == before
        }
        return checkNotNull(last)
    }

    private fun tap(window: View, text: Int, flags: Int) {
        val bounds = waitForStillButton(text)
        val origin = IntArray(2)
        val downAt = SystemClock.uptimeMillis()
        runOnMainSync {
            window.getLocationOnScreen(origin)
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                val event = buildTouch(downAt, action, bounds.exactCenterX() - origin[0], bounds.exactCenterY() - origin[1], flags)
                window.dispatchTouchEvent(event)
                event.recycle()
            }
        }
        waitForIdleSync()
    }

    private fun buildTouch(downAt: Long, action: Int, x: Float, y: Float, flags: Int): MotionEvent {
        val finger = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER }
        val place = MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = 1f; size = 1f }
        return MotionEvent.obtain(
            downAt, SystemClock.uptimeMillis(), action, 1, arrayOf(finger), arrayOf(place),
            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, flags,
        )
    }

    private fun findText(text: Int): AccessibilityNodeInfo? {
        uiAutomation.clearCache()
        val name = targetContext.getString(text)
        val root = uiAutomation.rootInActiveWindow?.takeIf { it.packageName == targetContext.packageName } ?: return null
        return listNodes(root).firstOrNull { it.text?.toString() == name }
    }

    private fun listNodes(node: AccessibilityNodeInfo): List<AccessibilityNodeInfo> =
        listOf(node) + (0 until node.childCount).mapNotNull(node::getChild).flatMap(::listNodes)

    private fun waitUntil(problem: String, isTrue: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + TIMEOUT_MS
        while (!isTrue()) {
            check(SystemClock.uptimeMillis() < deadline) { problem }
            SystemClock.sleep(POLL_MS)
        }
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
        const val POLL_MS = 100L
        const val SETTLE_MS = 500L
    }
}
