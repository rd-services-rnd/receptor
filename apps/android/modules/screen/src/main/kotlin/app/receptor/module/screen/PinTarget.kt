package app.receptor.module.screen

import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.delay
import receptor.core.apps.SystemPackages
import receptor.core.modules.pin.PinPlacement
import receptor.core.modules.pin.PinRequest
import receptor.core.modules.screen.Node
import receptor.core.modules.screen.ScreenRefusal
import receptor.core.modules.screen.ScreenReply
import receptor.core.modules.screen.ScreenRequest
import receptor.core.screen.SavedPin

internal class PinTarget private constructor(
    private val service: ScreenService,
    private val pkg: String,
    private val window: Int,
    private val field: AccessibilityNodeInfo,
    private val keys: List<AccessibilityNodeInfo>,
    private val enter: AccessibilityNodeInfo?,
    val snapshot: ScreenReply.Snapshot,
) {
    private val expected = field.toField()

    fun requireMatch(args: ScreenRequest.PreparePin) {
        if (args.packageName != pkg || args.field.snapshotId != snapshot.snapshotId ||
            args.field.id != snapshot.nodes.first().id || args.keys.map { it.id } != snapshot.nodes.drop(1).map(Node::id)
        ) throw ModuleCallFailure(ScreenRefusal.MOVED)
        requireField()
    }

    private fun requireField() {
        if (ScreenService.instance !== service) throw ModuleCallFailure(ScreenRefusal.UNAVAILABLE)
        service.clearCache()
        val root = service.requirePinRoot(pkg, window)
        val focus = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (!field.refresh() || field.windowId != window || field.packageName?.toString() != pkg ||
            !field.isVisibleToUser || field.toField() != expected || (focus != null && focus != field) ||
            !(field.isPassword || pkg == SystemPackages.SYSTEM_UI && PinPlacement.isLockField(field.toScreenNode(1, null, pkg)))
        ) throw ModuleCallFailure(ScreenRefusal.MOVED)
    }

    suspend fun type(pin: SavedPin) {
        try {
            if (keys.isEmpty()) {
                requirePinWindow(service, pkg, window)
                requireField()
                if (!field.isEditable || !ScreenActs.setText(field, pin.revealDigitsToSealOrType())) throw ModuleCallFailure(ScreenRefusal.FAILED)
                return
            }
            for (digit in pin.revealDigitsToSealOrType()) {
                val index = digit.digitToInt()
                val key = keys[index]
                val expectedKey = snapshot.nodes[index + 1]
                requirePinWindow(service, pkg, window)
                requireField()
                service.guard.requireAllowed(key.packageName?.toString(), key.windowId, key.isSensitiveField())
                if (!key.refresh() || key.packageName?.toString() != expectedKey.packageName ||
                    key.toScreenNode(expectedKey.id, null, expectedKey.packageName) != expectedKey
                ) throw ModuleCallFailure(ScreenRefusal.MOVED)
                press(key)
                delay(DIGIT_INTERVAL_MS)
            }
            if (enter != null) {
                delay(SUBMIT_DELAY_MS)
                if (!service.isPhoneLocked() || service.rootInActiveWindow?.windowId != window) return
                requirePinWindow(service, pkg, window)
                requireField()
                if (!enter.refresh() || enter.windowId != window || enter.packageName?.toString() != pkg ||
                    !PinPlacement.isLockEnter(enter.toScreenNode(1, null, pkg))
                ) throw ModuleCallFailure(ScreenRefusal.MOVED)
                press(enter)
            }
        } finally {
            service.clearCache()
        }
    }

    private fun press(node: AccessibilityNodeInfo) {
        service.guard.requireAllowed(node.packageName?.toString(), node.windowId, node.isSensitiveField())
        if (!node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) throw ModuleCallFailure(ScreenRefusal.FAILED)
    }

    companion object {
        private const val DIGIT_INTERVAL_MS = 150L
        private const val SUBMIT_DELAY_MS = 100L

        fun find(
            service: ScreenService, request: ScreenRequest.Snapshot, window: Int, snapshot: ScreenReply.Snapshot,
            source: (Int) -> AccessibilityNodeInfo,
        ): PinTarget? {
            val pkg = request.packageName
            val place = PinPlacement.find(PinRequest.FindPlace(pkg, snapshot.nodes, snapshot.windows)) ?: return null
            val field = source(place.field.id)
            val keys = place.keys.map { source(it.id) }
            val enter = if (pkg == SystemPackages.SYSTEM_UI) snapshot.nodes.firstOrNull(PinPlacement::isLockEnter)?.let { source(it.id) } else null
            val target = place.field.copy(parent = null, labelFor = null, text = null, desc = null, hint = null)
            val facts = listOf(target) + place.keys.map { it.copy(parent = null, labelFor = null) }
            val limited = ScreenReply.Snapshot(snapshot.snapshotId, facts, snapshot.windows)
            return PinTarget(service, pkg, window, field, keys, enter, limited).also { it.requireField() }
        }
    }
}
