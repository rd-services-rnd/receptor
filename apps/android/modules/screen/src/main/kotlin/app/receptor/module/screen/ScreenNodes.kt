package app.receptor.module.screen

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import receptor.core.modules.screen.Bounds
import receptor.core.modules.screen.Field
import receptor.core.modules.screen.Node
import receptor.core.modules.screen.NodeFlag
import receptor.core.modules.screen.ScreenLimits
import receptor.core.screen.NodeTraversal

internal val nodeTraversal = NodeTraversal<AccessibilityNodeInfo>(
    childCount = AccessibilityNodeInfo::getChildCount,
    childAt = AccessibilityNodeInfo::getChild,
)

internal fun AccessibilityNodeInfo.toBounds(): Bounds {
    val rect = Rect().also(::getBoundsInScreen)
    return Bounds(rect.left, rect.top, rect.right, rect.bottom)
}

internal fun AccessibilityNodeInfo.toField() = Field(
    viewIdResourceName.capCodePoints(),
    className.capCodePoints(ScreenLimits.NODE_CLASS_MAX_CODE_POINTS),
    toBounds(),
)

internal fun AccessibilityNodeInfo.toScreenNode(id: Int, parent: Int?, packageName: String): Node {
    val field = toField()
    return Node(
        id, parent, packageName, field.bounds,
        buildSet {
            if (isClickable) add(NodeFlag.CLICKABLE)
            if (isLongClickable) add(NodeFlag.LONG_CLICKABLE)
            if (isScrollable) add(NodeFlag.SCROLLABLE)
            if (isEditable) add(NodeFlag.EDITABLE)
            if (isPassword) add(NodeFlag.PASSWORD)
            if (isVisibleToUser) add(NodeFlag.VISIBLE)
            if (isFocused) add(NodeFlag.FOCUSED)
            if (isEnabled) add(NodeFlag.ENABLED)
            if (isCheckable) add(NodeFlag.CHECKABLE)
            if (isChecked) add(NodeFlag.CHECKED)
            if (isSelected) add(NodeFlag.SELECTED)
        },
        text.takeUnless { isPassword }.capCodePoints(),
        contentDescription.capCodePoints(),
        field.res, toRole(), field.className, hintText.capCodePoints(),
    )
}

private fun AccessibilityNodeInfo.toRole(): String {
    val name = className?.toString().orEmpty()
    return when {
        isEditable || name.endsWith("EditText") -> "field"
        name.endsWith("Switch") -> "switch"
        isCheckable || name.endsWith("CheckBox") -> "checkbox"
        name.endsWith("Button") || (isClickable && name.endsWith("View")) -> "button"
        name.endsWith("ImageView") -> "image"
        else -> "text"
    }
}

internal fun CharSequence?.capCodePoints(limit: Int = ScreenLimits.NODE_TEXT_MAX_CODE_POINTS): String? {
    val value = this?.toString() ?: return null
    return if (value.codePointCount(0, value.length) <= limit) value else value.substring(0, value.offsetByCodePoints(0, limit))
}
