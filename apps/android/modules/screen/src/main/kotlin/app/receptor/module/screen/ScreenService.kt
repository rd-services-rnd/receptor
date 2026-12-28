package app.receptor.module.screen

import android.accessibilityservice.AccessibilityService
import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.delay
import receptor.core.modules.ModulePackageName
import receptor.core.modules.screen.ScreenRefusal
import receptor.core.wire.Wire

class ScreenService : AccessibilityService() {
    internal val guard = ScreenGuard({ ScreenProtection.read(this) }, { ScreenProtection.notifyOwner(this) })

    private var lastChangeAtMs = 0L
    internal var windowRevision = 0L
        private set

    internal fun sendApprovedActivity(activity: PendingIntent) {
        require(activity.creatorPackage == Wire.BROKER_PACKAGE && activity.isActivity && activity.isImmutable)
        val mode = if (Build.VERSION.SDK_INT >= 36) ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
            else ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
        val options = ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(mode)
        activity.send(this, 0, null, null, null, null, options.toBundle())
    }

    override fun onServiceConnected() {
        instance = this
        onFrontChanged?.invoke(visibleFrontPackage())
    }

    override fun onUnbind(intent: Intent?): Boolean {
        if (instance === this) {
            instance = null
            onFrontChanged?.invoke(null)
        }
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        lastChangeAtMs = SystemClock.uptimeMillis()
        windowRevision++
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            onFrontChanged?.invoke(visibleFrontPackage())
        }
    }

    override fun onInterrupt() = Unit

    private fun visibleFrontPackage(): String? {
        val root = rootInActiveWindow ?: return null
        val pkg = root.packageName?.toString()?.takeIf(ModulePackageName::isValid) ?: return null
        return pkg.takeIf { guard.isAllowed(pkg, root.windowId, root.hasSensitiveFocus()) }
    }

    private fun AccessibilityNodeInfo.hasSensitiveFocus() =
        isSensitiveField() || findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.isSensitiveField() == true

    internal fun readFrontPackage(identityOnly: Boolean = false): String? {
        val root = rootInActiveWindow ?: return null
        val pkg = root.packageName?.toString()?.takeIf(ModulePackageName::isValid)
        val sensitive = if (identityOnly) {
            listOfNotNull(root, root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)).any { it.isSensitiveField() && !it.isPassword }
        } else root.hasSensitiveFocus()
        guard.requireAllowed(pkg, root.windowId, sensitive)
        return pkg
    }

    internal fun requireFront(packageName: String, windowId: Int? = null): AccessibilityNodeInfo {
        val root = requirePinRoot(packageName, windowId)
        if (root.hasSensitiveFocus()) guard.refuse()
        return root
    }

    internal fun requirePinRoot(packageName: String, windowId: Int? = null): AccessibilityNodeInfo {
        val root = rootInActiveWindow ?: throw ModuleCallFailure(ScreenRefusal.MOVED)
        guard.requireAllowed(root.packageName?.toString(), root.windowId, false)
        if (root.packageName?.toString() != packageName || (windowId != null && root.windowId != windowId)) {
            throw ModuleCallFailure(ScreenRefusal.MOVED)
        }
        return root
    }

    internal suspend fun awaitIdleThenClearCache() {
        val deadlineMs = SystemClock.uptimeMillis() + MAX_IDLE_WAIT_MS
        while (SystemClock.uptimeMillis() - lastChangeAtMs < QUIET_PERIOD_MS && SystemClock.uptimeMillis() < deadlineMs) {
            delay(IDLE_POLL_MS)
        }
        clearCache()
    }

    companion object {
        private const val MAX_IDLE_WAIT_MS = 3_000L
        private const val QUIET_PERIOD_MS = 300L
        private const val IDLE_POLL_MS = 50L
        internal var instance: ScreenService? = null
            private set
        internal var onFrontChanged: ((String?) -> Unit)? = null
    }
}
