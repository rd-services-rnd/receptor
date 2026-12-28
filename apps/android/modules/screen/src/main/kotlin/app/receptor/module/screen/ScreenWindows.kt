package app.receptor.module.screen

import android.graphics.Region
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import receptor.core.modules.ModulePackageName
import receptor.core.modules.screen.Field
import receptor.core.modules.screen.ScreenLimits
import receptor.core.modules.screen.ScreenRefusal
import receptor.core.modules.screen.Window
import receptor.core.modules.screen.WindowType
import receptor.core.screen.NodeTraversal.Next

internal object ScreenWindows {
    fun read(service: ScreenService, fieldWindowId: Int? = null): List<Window> =
        service.windows.mapNotNull { readWindow(service, it, fieldWindowId) }

    fun pinWindows(service: ScreenService, front: Int): List<Window> = service.windows.mapNotNull { window ->
        val type = when {
            window.id == front -> WindowType.APPLICATION
            window.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD -> WindowType.INPUT_METHOD
            else -> return@mapNotNull null
        }
        val pkg = window.root?.packageName?.toString() ?: return@mapNotNull null
        service.guard.requireAllowed(pkg, window.id, false)
        Window(window.id, type, pkg, window.isActive, emptyList(), emptyList())
    }

    fun findWindowAt(service: ScreenService, x: Int, y: Int): AccessibilityWindowInfo? =
        service.windows.firstOrNull { Region().also(it::getRegionInScreen).contains(x, y) }

    fun findKeyboardRoot(service: ScreenService, windowId: Int): AccessibilityNodeInfo? =
        service.windows.firstOrNull { it.id == windowId && it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }?.root

    private fun readWindow(service: ScreenService, window: AccessibilityWindowInfo, fieldWindowId: Int?): Window? {
        val root = window.root
        val pkg = root?.packageName?.toString()?.takeIf(ModulePackageName::isValid)
        val type = when (window.type) {
            AccessibilityWindowInfo.TYPE_APPLICATION -> WindowType.APPLICATION
            AccessibilityWindowInfo.TYPE_INPUT_METHOD -> WindowType.INPUT_METHOD
            AccessibilityWindowInfo.TYPE_SYSTEM -> WindowType.SYSTEM
            AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY -> WindowType.ACCESSIBILITY_OVERLAY
            AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER -> WindowType.SPLIT_DIVIDER
            else -> throw ModuleCallFailure(ScreenRefusal.FAILED)
        }
        if (type == WindowType.ACCESSIBILITY_OVERLAY && pkg == service.packageName) return null
        if (pkg != null) service.guard.requireAllowed(pkg, window.id, root?.isSensitiveField() == true)
        val texts = linkedSetOf<String>()
        val fields = if (window.id == fieldWindowId) mutableListOf<Field>() else null
        var visitedNodes = 0
        nodeTraversal.visit(listOfNotNull(root)) { node, depth ->
            if (++visitedNodes > MAX_WINDOW_NODES || depth > MAX_WINDOW_DEPTH) throw ModuleCallFailure(ScreenRefusal.FAILED)
            if (node.isVisibleToUser) {
                service.guard.requireAllowed(node.packageName?.toString(), node.windowId, node.isSensitiveField())
                node.text.takeUnless { node.isPassword }.capCodePoints(ScreenLimits.WINDOW_TEXT_MAX_CODE_POINTS)?.let(texts::add)
                node.contentDescription.capCodePoints(ScreenLimits.WINDOW_TEXT_MAX_CODE_POINTS)?.let(texts::add)
                if (texts.size > ScreenLimits.WINDOW_MAX_TEXTS) throw ModuleCallFailure(ScreenRefusal.FAILED)
            }
            if (fields != null && (node.isEditable || node.isPassword)) fields += node.toField()
            Next.Children(depth + 1)
        }
        val tags = window.locales.let { locales ->
            (0 until minOf(locales.size(), ScreenLimits.WINDOW_MAX_LOCALES)).map { locales[it].toLanguageTag() }
        }
        return Window(window.id, type, pkg, window.isActive, tags, texts.toList(), fields)
    }

    private const val MAX_WINDOW_NODES = 8_192
    private const val MAX_WINDOW_DEPTH = 256
}
