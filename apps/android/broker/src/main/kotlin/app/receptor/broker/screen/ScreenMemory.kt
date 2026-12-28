package app.receptor.broker.screen

import receptor.core.modules.screen.Node
import java.util.concurrent.ConcurrentHashMap

internal class ScreenNode(val node: Node)

internal object ScreenMemory {
    private val dumps = ConcurrentHashMap<String, Map<String, ScreenNode>>()
    fun put(connectionId: String, nodes: Map<String, ScreenNode>) { dumps[connectionId] = nodes }
    fun find(connectionId: String, id: String): ScreenNode? = dumps[connectionId]?.get(id)
}
