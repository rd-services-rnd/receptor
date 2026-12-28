package app.receptor.module.screen

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.suspendCancellableCoroutine
import receptor.core.modules.screen.NodeRef
import receptor.core.modules.screen.Point
import receptor.core.modules.screen.PressKind
import receptor.core.modules.screen.ScreenKey
import receptor.core.modules.screen.ScreenRefusal
import receptor.core.modules.screen.ScreenRequest
import receptor.core.screen.NodePress
import kotlin.coroutines.resume

internal class ScreenActs(private val service: ScreenService, private val snapshots: ScreenSnapshots, private val indicator: ActingIndicator) {
    suspend fun press(args: ScreenRequest.Press) {
        val pkg = args.packageName
        val window = service.requireFront(pkg).windowId
        val kind = args.kind
        val done = when (val target = args.target) {
            is Point -> {
                requirePoint(pkg, target)
                gesture(pkg, window, listOf(target), kind.toNodePress().durationMs)
            }
            is NodeRef -> {
                val node = snapshots.resolve(service, pkg, target, allowKeyboard = true)
                service.requireFront(pkg, window)
                when (kind) {
                    PressKind.SCROLL_FORWARD -> node.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                    PressKind.SCROLL_BACKWARD -> node.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
                    PressKind.TAP, PressKind.LONG -> pressNode(node, kind.toNodePress(), pkg, window)
                }
            }
        }
        if (!done) throw ModuleCallFailure(ScreenRefusal.FAILED)
    }

    suspend fun gesture(args: ScreenRequest.Gesture) {
        val pkg = args.packageName
        val window = service.requireFront(pkg).windowId
        args.points.forEach { requirePoint(pkg, it) }
        if (!gesture(pkg, window, args.points, args.durationMs.toLong())) throw ModuleCallFailure(ScreenRefusal.FAILED)
    }

    fun type(args: ScreenRequest.Type) {
        val node = snapshots.resolve(service, args.packageName, args.target)
        service.requireFront(args.packageName, node.windowId)
        service.guard.requireAllowed(node.packageName?.toString(), node.windowId, node.isSensitiveField())
        if (!node.isEditable) throw ModuleCallFailure(ScreenRefusal.FAILED)
        ScreenTyping.type(args, { node.text }, { setText(node, it) }, ::forgetCachedNodes)
    }

    private fun forgetCachedNodes() {
        snapshots.clear()
        service.clearCache()
    }

    fun key(args: ScreenRequest.Key) {
        service.requireFront(args.packageName)
        val action = when (args.key) {
            ScreenKey.BACK -> AccessibilityService.GLOBAL_ACTION_BACK
            ScreenKey.HOME -> AccessibilityService.GLOBAL_ACTION_HOME
            ScreenKey.RECENTS -> AccessibilityService.GLOBAL_ACTION_RECENTS
            ScreenKey.NOTIFICATIONS -> AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
            ScreenKey.QUICK_SETTINGS -> AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
            ScreenKey.LOCK -> AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN
        }
        if (!service.performGlobalAction(action)) throw ModuleCallFailure(ScreenRefusal.FAILED)
    }

    private suspend fun pressNode(
        node: AccessibilityNodeInfo,
        kind: NodePress.Kind,
        frontPkg: String,
        window: Int,
    ): Boolean {
        service.requireFront(frontPkg, window)
        val touchPkg = node.packageName?.toString() ?: throw ModuleCallFailure(ScreenRefusal.MOVED)
        val touchWindowId = node.windowId.takeIf { it != window }
        val pressTarget = nodePress.toPressTarget(node)
        if (!pressTarget.refresh() || pressTarget.packageName?.toString() != touchPkg || pressTarget.windowId != node.windowId) {
            throw ModuleCallFailure(ScreenRefusal.MOVED)
        }
        val point = Rect().also(pressTarget::getBoundsInScreen).let { Point(it.centerX(), it.centerY()) }
        requirePoint(touchPkg, point, touchWindowId)
        return nodePress.press(node, kind) { fallback, durationMs ->
            val position = Rect().also(fallback::getBoundsInScreen).let { Point(it.centerX(), it.centerY()) }
            requirePoint(touchPkg, position, touchWindowId)
            gesture(frontPkg, window, listOf(position), durationMs)
        }
    }

    private suspend fun gesture(pkg: String, window: Int, points: List<Point>, durationMs: Long): Boolean =
        suspendCancellableCoroutine { result ->
            val path = Path().apply {
                moveTo(points.first().x.toFloat(), points.first().y.toFloat())
                for (point in points.drop(1)) lineTo(point.x.toFloat(), point.y.toFloat())
            }
            val stroke = GestureDescription.StrokeDescription(path, 0, durationMs)
            service.requireFront(pkg, window)
            val dispatched = service.dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(),
                object : AccessibilityService.GestureResultCallback() {
                    override fun onCompleted(description: GestureDescription?) = result.resume(true)
                    override fun onCancelled(description: GestureDescription?) = result.resume(false)
                }, null)
            if (!dispatched) result.resume(false)
        }

    private fun requirePoint(pkg: String, point: Point, windowId: Int? = null) {
        val window = ScreenWindows.findWindowAt(service, point.x, point.y)
        if (indicator.covers(point) || window?.root?.packageName?.toString() != pkg || (windowId != null && window.id != windowId)) {
            throw ModuleCallFailure(ScreenRefusal.MOVED)
        }
    }

    companion object {
        private val nodePress = NodePress<AccessibilityNodeInfo>(
            parent = AccessibilityNodeInfo::getParent,
            isClickable = AccessibilityNodeInfo::isClickable,
            click = { node, isLong ->
                node.performAction(if (isLong) AccessibilityNodeInfo.ACTION_LONG_CLICK else AccessibilityNodeInfo.ACTION_CLICK)
            },
        )

        fun setText(node: AccessibilityNodeInfo, text: String): Boolean = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,
            Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) })

        private fun PressKind.toNodePress(): NodePress.Kind =
            if (this == PressKind.LONG) NodePress.Kind.LONG_TAP else NodePress.Kind.TAP
    }
}
