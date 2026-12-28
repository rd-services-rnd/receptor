package app.receptor.broker.screen

import receptor.core.modules.screen.Bounds
import receptor.core.modules.screen.Node
import receptor.core.modules.screen.NodeFlag
import receptor.core.modules.screen.NodeRef
import receptor.core.modules.screen.Point
import receptor.core.modules.screen.ScreenReply
import receptor.core.modules.screen.ScreenRefusal
import receptor.core.modules.screen.WindowType

internal class ScreenFrame(val packageName: String, private val snapshot: ScreenReply.Snapshot) {
    val nodes = snapshot.nodes
    val windows = snapshot.windows
    val keyboardPackage = windows.firstOrNull { it.type == WindowType.INPUT_METHOD }?.packageName
    private val byId = nodes.associateBy(Node::id)

    fun requireSameApp(previous: ScreenFrame) {
        if (packageName != previous.packageName) throw ScreenRefusal.MOVED.toFailure()
    }

    fun toRef(node: Node) = NodeRef(snapshot.snapshotId, node.id)

    fun parents(node: Node): Sequence<Node> = generateSequence(node) { byId[it.parent] }

    fun findAt(point: Point): Node? = nodes.lastOrNull { NodeFlag.VISIBLE in it.flags && it.bounds.contains(point) }

    fun canPress(start: Point, end: Point, touchSlopPx: Int): Boolean = nodes.any { node ->
        NodeFlag.VISIBLE in node.flags && (NodeFlag.CLICKABLE in node.flags || NodeFlag.LONG_CLICKABLE in node.flags) &&
            node.bounds.contains(start) && node.bounds.containsWithin(end, touchSlopPx)
    }

    fun requireElement(previous: Node): Node =
        nodes.singleOrNull { it.bounds == previous.bounds && it.matchesTarget(previous) }
            ?: throw ScreenRefusal.MOVED.toFailure()

    fun requirePointTarget(point: Point, previous: Node?) {
        val current = findAt(point)
        if (previous == null && current == null) return
        if (previous == null || current == null || !current.matchesTarget(previous)) throw ScreenRefusal.MOVED.toFailure()
    }
}

internal fun Bounds.contains(point: Point): Boolean = point.x in left until right && point.y in top until bottom
private fun Bounds.containsWithin(point: Point, marginPx: Int): Boolean =
    point.x.toLong() in left.toLong() - marginPx..right.toLong() + marginPx && point.y.toLong() in top.toLong() - marginPx..bottom.toLong() + marginPx

internal fun Bounds.centreX(): Int = ((left.toLong() + right) shr 1).toInt()
internal fun Bounds.centreY(): Int = ((top.toLong() + bottom) shr 1).toInt()

internal fun Node.matchesTarget(previous: Node): Boolean =
    packageName == previous.packageName && res == previous.res && className == previous.className &&
        text == previous.text && desc == previous.desc && hint == previous.hint && role == previous.role &&
        (NodeFlag.PASSWORD in flags) == (NodeFlag.PASSWORD in previous.flags)
