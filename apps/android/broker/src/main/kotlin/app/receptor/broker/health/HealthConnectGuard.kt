package app.receptor.broker.health

import app.receptor.broker.screen.ScreenFrame
import receptor.core.modules.screen.Node
import receptor.core.modules.screen.NodeFlag
import receptor.core.policy.HealthConnectAccess
import java.util.Locale

object HealthConnectGuard {
    internal fun isAccessSwitchClass(className: String): Boolean =
        className.endsWith("Switch") || className.endsWith("SwitchCompat") || className.endsWith("MaterialSwitch")

    internal fun findRefusal(frame: ScreenFrame?, target: Node?, tap: Boolean = target != null): HealthConnectAccess.Refusal? {
        if (frame == null) return HealthConnectAccess.Refusal.Guarded("Receptor couldn't read this Health Connect screen")
        val nodes = frame.nodes.filter { NodeFlag.VISIBLE in it.flags }.mapNotNull { node ->
            val text = (node.text ?: node.desc)?.trim()?.lowercase(Locale.ROOT).orEmpty()
            val isSwitch = isAccessSwitchClass(node.className.orEmpty())
            if (text.isEmpty() && !isSwitch) null else HealthConnectAccess.Node(text, node.bounds.top, isSwitch)
        }
        val parents = target?.let { frame.parents(it).take(3).toList() }.orEmpty()
        val words = parents.flatMap { listOfNotNull(it.text, it.desc) }.map { it.trim().lowercase(Locale.ROOT) }.filter(String::isNotEmpty)
        val ids = parents.mapNotNull { it.res?.substringAfter(":id/") }
        val window = frame.windows.firstOrNull { it.packageName == frame.packageName && it.active }
            ?: frame.windows.firstOrNull { it.packageName == frame.packageName }
        val languages = window?.locales.orEmpty().map { Locale.forLanguageTag(it).language }.ifEmpty { listOf(Locale.getDefault().language) }
        return HealthConnectAccess.findRefusal(nodes, words, languages, tap, ids)
    }
}
