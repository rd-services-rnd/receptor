package app.receptor.module.screen

import receptor.core.modules.screen.ScreenRefusal
import receptor.core.modules.screen.ScreenRequest
import receptor.core.modules.screen.Window
import receptor.core.modules.screen.WindowType

internal class SnapshotWindows(request: ScreenRequest.Snapshot, val appWindowId: Int, windows: List<Window>) {
    private val appPackage = request.packageName
    val keyboardPackages = if (request.keyboard) {
        windows.filter { it.type == WindowType.INPUT_METHOD && it.packageName != null }
            .associate { it.id to checkNotNull(it.packageName) }
    } else emptyMap()

    fun findPackage(windowId: Int): String? =
        if (windowId == appWindowId) appPackage else keyboardPackages[windowId]

    fun requireFront(packageName: String, windowId: Int) {
        if (packageName != appPackage || windowId != appWindowId) throw ModuleCallFailure(ScreenRefusal.MOVED)
    }

    fun requireTargetPackage(windowId: Int, allowKeyboard: Boolean, readKeyboardPackage: (Int) -> String?): String {
        if (windowId == appWindowId) return appPackage
        val expected = keyboardPackages[windowId]
        if (!allowKeyboard || expected == null || readKeyboardPackage(windowId) != expected) {
            throw ModuleCallFailure(ScreenRefusal.MOVED)
        }
        return expected
    }
}
