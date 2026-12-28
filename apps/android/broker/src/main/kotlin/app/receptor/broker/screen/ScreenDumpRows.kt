package app.receptor.broker.screen

import app.receptor.broker.BrokerApp
import app.receptor.broker.phone.HiddenNotifications
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.modules.screen.Node
import receptor.core.modules.screen.NodeFlag

internal object ScreenDumpRows {
    class Dump(val nodes: Map<String, ScreenNode>, val records: List<JsonObject>, val text: String)

    fun build(app: BrokerApp, frame: ScreenFrame, all: Boolean): Dump {
        val readable = HiddenNotifications.getReadableNodes(app, frame.packageName)
        val nodes = linkedMapOf<String, ScreenNode>()
        val records = mutableListOf<JsonObject>()
        val lines = StringBuilder("app: ${frame.packageName}\n")
        val depths = mutableMapOf<Int, Int>()
        for (node in frame.nodes) {
            val depth = node.parent?.let { depths[it] } ?: 0
            depths[node.id] = depth
            if (NodeFlag.VISIBLE !in node.flags || !readable.isReadable(node.text, node.desc)) continue
            val display = toDisplayNode(app, frame.packageName, node)
            val text = display.text
            val desc = display.desc
            val actionable = node.flags.any { it in actions }
            if (!all && !actionable && text.isNullOrBlank() && desc.isNullOrBlank()) continue
            val id = "n${nodes.size + 1}"
            val kind = ScreenText.redact(app, node.className?.substringAfterLast('.')) ?: "View"
            val viewId = ScreenText.redact(app, node.res)
            val flags = toDisplayFlags(node)
            val bounds = node.bounds
            val width = bounds.right.toLong() - bounds.left
            val height = bounds.bottom.toLong() - bounds.top
            nodes[id] = ScreenNode(toTarget(display))
            depths[node.id] = depth + 1
            lines.append("  ".repeat(depth)).append(id).append(' ').append(kind)
            text?.takeIf(String::isNotBlank)?.let { lines.append(" \"").append(it.replace("\n", "⏎").take(200)).append('"') }
            desc?.takeIf { it.isNotBlank() && it != text }?.let { lines.append(" (").append(it.take(120)).append(')') }
            if (flags.isNotEmpty()) lines.append(" [").append(flags.joinToString(",")).append(']')
            lines.append(" @").append(bounds.centreX()).append(',').append(bounds.centreY()).append(' ').append(width).append('x').append(height)
            viewId?.let { lines.append(" #").append(it.substringAfter(":id/")) }
            lines.append('\n')
            records += buildJsonObject {
                put("id", id)
                put("depth", depth)
                put("kind", kind)
                text?.let { put("text", it) }
                desc?.let { put("desc", it) }
                put("flags", JsonArray(flags.map(::JsonPrimitive)))
                put("x", bounds.centreX())
                put("y", bounds.centreY())
                put("w", width)
                put("h", height)
                viewId?.let { put("view_id", it) }
            }
        }
        return Dump(nodes, records, lines.toString())
    }

    fun toTarget(display: Node) = if (NodeFlag.PASSWORD in display.flags) display.copy(text = null) else display

    fun toDisplayNode(app: BrokerApp, packageName: String, node: Node): Node {
        val isMasked = app.typedPinMask.isMasked(packageName, node.toField())
        val text = when {
            isMasked && node.text.isNullOrEmpty() && node.desc.isNullOrEmpty() -> null
            isMasked || NodeFlag.PASSWORD in node.flags -> "•••"
            else -> ScreenText.redact(app, node.text)
        }
        val desc = if (isMasked || NodeFlag.PASSWORD in node.flags) null else ScreenText.redact(app, node.desc)
        return node.copy(text = text, desc = desc, hint = null)
    }

    private fun toDisplayFlags(node: Node) = buildList {
        if (NodeFlag.CLICKABLE in node.flags) add("click")
        if (NodeFlag.LONG_CLICKABLE in node.flags) add("long")
        if (NodeFlag.EDITABLE in node.flags) add("edit")
        if (NodeFlag.CHECKABLE in node.flags) add(if (NodeFlag.CHECKED in node.flags) "checked" else "unchecked")
        if (NodeFlag.SCROLLABLE in node.flags) add("scroll")
        if (NodeFlag.FOCUSED in node.flags) add("focused")
        if (NodeFlag.ENABLED !in node.flags) add("disabled")
        if (NodeFlag.SELECTED in node.flags) add("selected")
    }

    private val actions = setOf(NodeFlag.CLICKABLE, NodeFlag.LONG_CLICKABLE, NodeFlag.EDITABLE, NodeFlag.CHECKABLE, NodeFlag.SCROLLABLE)
}
