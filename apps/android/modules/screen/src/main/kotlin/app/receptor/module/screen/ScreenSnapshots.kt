package app.receptor.module.screen

import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.serialization.json.Json
import receptor.core.modules.ModuleProtocol
import receptor.core.modules.screen.Node
import receptor.core.modules.screen.NodeFlag
import receptor.core.modules.screen.NodeRef
import receptor.core.modules.screen.ScreenLimits
import receptor.core.modules.screen.ScreenRefusal
import receptor.core.modules.screen.ScreenReply
import receptor.core.modules.screen.ScreenRequest
import receptor.core.screen.NodeTraversal.Next
import java.util.UUID

internal class ScreenSnapshots {
    private class Element(val source: AccessibilityNodeInfo, val node: Node)
    private class Snapshot(val scope: SnapshotWindows, val nodes: Map<Int, Element>)

    private val snapshots = LinkedHashMap<String, Snapshot>()

    private var pinTarget: PinTarget? = null

    fun clear() {
        snapshots.clear()
        pinTarget = null
    }

    fun takePinTarget(args: ScreenRequest.PreparePin): PinTarget {
        val target = pinTarget ?: throw ModuleCallFailure(ScreenRefusal.MOVED)
        pinTarget = null
        target.requireMatch(args)
        return target
    }

    fun read(service: ScreenService, args: ScreenRequest.Snapshot): ScreenReply.Snapshot {
        val pkg = args.packageName
        val root = if (args.keyboard) service.requirePinRoot(pkg) else service.requireFront(pkg)
        val windows = if (args.keyboard) ScreenWindows.pinWindows(service, root.windowId) else ScreenWindows.read(service)
        val scope = SnapshotWindows(args, root.windowId, windows)
        val roots = listOf(root) + scope.keyboardPackages.mapNotNull { (id, keyboardPackage) ->
            ScreenWindows.findKeyboardRoot(service, id)?.takeIf { it.packageName?.toString() == keyboardPackage }
        }
        val id = UUID.randomUUID().toString()
        val budgetBytes = ModuleProtocol.REPLY_MAX_BYTES - Json.encodeToString(ScreenReply.Snapshot(id, emptyList(), windows)).toByteArray().size
        val nodes = linkedMapOf<AccessibilityNodeInfo, Node>()
        var usedBytes = 0
        nodeTraversal.visit(roots) { node, depth ->
            val nodePackage = scope.findPackage(node.windowId) ?: return@visit Next.Skip
            if (node.packageName?.toString() != nodePackage || !node.isVisibleToUser) return@visit Next.Skip
            if (nodes.size >= ScreenLimits.SNAPSHOT_MAX_NODES || depth >= MAX_SNAPSHOT_DEPTH) return@visit Next.Stop
            service.guard.requireAllowed(nodePackage, node.windowId, node.isSensitiveField() && !(args.keyboard && nodePackage == pkg && node.isPassword))
            val wire = node.toScreenNode(nodes.size + 1, nodes[node.parent]?.id, nodePackage)
            val entryBytes = Json.encodeToString(wire.copy(labelFor = ScreenLimits.SNAPSHOT_MAX_NODES)).toByteArray().size + 1
            if (usedBytes + entryBytes > budgetBytes) return@visit Next.Stop
            usedBytes += entryBytes
            nodes[node] = wire
            Next.Children(depth + 1)
        }
        if (args.keyboard) {
            service.requirePinRoot(pkg, root.windowId)
            val sources = nodes.entries.associate { it.value.id to it.key }
            val snapshot = ScreenReply.Snapshot(id, nodes.values.toList(), windows)
            pinTarget = PinTarget.find(service, args, root.windowId, snapshot, sources::getValue)
            return pinTarget?.snapshot ?: ScreenReply.Snapshot(id, emptyList(), windows)
        }
        service.requireFront(pkg, root.windowId)
        val facts = nodes.map { (source, wire) -> wire.copy(labelFor = nodes[source.labelFor]?.id) }
        remember(id, scope, nodes.entries.associate { (source, wire) -> wire.id to Element(source, wire) })
        return ScreenReply.Snapshot(id, facts, windows)
    }

    fun findMatches(service: ScreenService, pkg: String, matches: (Node) -> Boolean): List<ScreenReply.Match> {
        val snapshot = read(service, ScreenRequest.Snapshot(pkg))
        return snapshot.nodes.filter { NodeFlag.VISIBLE in it.flags && matches(it) }
            .map { ScreenReply.Match(snapshot.snapshotId, it) }
    }

    fun resolve(service: ScreenService, pkg: String, ref: NodeRef, allowKeyboard: Boolean = false): AccessibilityNodeInfo {
        val snapshot = snapshots[ref.snapshotId] ?: throw ModuleCallFailure(ScreenRefusal.MOVED)
        snapshot.scope.requireFront(pkg, service.requireFront(pkg).windowId)
        val element = snapshot.nodes[ref.id] ?: throw ModuleCallFailure(ScreenRefusal.MOVED)
        val node = element.source
        val windowId = node.windowId
        val expectedPackage = snapshot.scope.requireTargetPackage(windowId, allowKeyboard) { id ->
            ScreenWindows.findKeyboardRoot(service, id)?.packageName?.toString()
        }
        if (!node.refresh() || node.windowId != windowId || node.packageName?.toString() != expectedPackage) {
            throw ModuleCallFailure(ScreenRefusal.MOVED)
        }
        if (node.toScreenNode(element.node.id, element.node.parent, expectedPackage) != element.node) {
            throw ModuleCallFailure(ScreenRefusal.MOVED)
        }
        service.guard.requireAllowed(expectedPackage, node.windowId, node.isSensitiveField())
        return node
    }

    private fun remember(id: String, scope: SnapshotWindows, nodes: Map<Int, Element>) {
        if (snapshots.values.firstOrNull()?.scope?.appWindowId != scope.appWindowId) clear()
        if (snapshots.size == MAX_SNAPSHOTS) snapshots.remove(snapshots.keys.first())
        snapshots[id] = Snapshot(scope, nodes)
    }

    companion object {
        private const val MAX_SNAPSHOTS = 16
        private const val MAX_SNAPSHOT_DEPTH = 256
    }
}
