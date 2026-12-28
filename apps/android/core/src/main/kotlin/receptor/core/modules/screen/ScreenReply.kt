package receptor.core.modules.screen

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import receptor.core.modules.ModulePackageName

sealed interface ScreenReply {
    @Serializable
    data object Empty : ScreenReply

    @Serializable
    class Snapshot(val snapshotId: String, val nodes: List<Node>, val windows: List<Window>) : ScreenReply {
        init {
            requireSnapshotId(snapshotId)
            requireSnapshotTree(nodes, windows)
        }
    }

    @Serializable
    class Match(val snapshotId: String, val node: Node) : ScreenReply {
        fun toRef() = NodeRef(snapshotId, node.id)

        init { requireSnapshotId(snapshotId) }
    }

    @Serializable
    class WaitFor(val match: Match?) : ScreenReply

    @Serializable
    class Screenshot(val width: Int, val height: Int, val windows: List<Window>) : ScreenReply {
        init {
            require(width in 1..ScreenLimits.IMAGE_MAX_EDGE_PX && height in 1..ScreenLimits.IMAGE_MAX_EDGE_PX)
            requireDistinctWindows(windows)
        }
    }

    @Serializable
    class FrontApp(@SerialName("package") val packageName: String?) : ScreenReply {
        init { require(packageName == null || ModulePackageName.isValid(packageName)) }
    }

    @Serializable
    data class SetupStatus(val version: Int, val avoidList: AvoidList) : ScreenReply {
        init { require(version == VERSION) }

        @Serializable
        enum class AvoidList {
            @SerialName("saved") SAVED,
            @SerialName("not_saved") NOT_SAVED,
            @SerialName("unreadable") UNREADABLE,
        }

        companion object {
            const val VERSION = 1
        }
    }
}

private fun requireDistinctWindows(windows: List<Window>) {
    require(windows.distinctBy(Window::id).size == windows.size)
}

internal fun requireSnapshotFacts(packageName: String, keyboard: Boolean, nodes: List<Node>, windows: List<Window>) {
    requireSnapshotTree(nodes, windows)
    requireSnapshotPackages(packageName, keyboard, nodes, windows)
}

internal fun requireSnapshotPackages(packageName: String, keyboard: Boolean, nodes: List<Node>, windows: List<Window>) {
    val keyboardPackages = if (keyboard) {
        windows.filter { it.type == WindowType.INPUT_METHOD }.mapNotNull(Window::packageName).toSet()
    } else emptySet()
    require(nodes.all { it.packageName == packageName || it.packageName in keyboardPackages })
    require(windows.any { it.packageName == packageName })
}

private fun requireSnapshotTree(nodes: List<Node>, windows: List<Window>) {
    require(nodes.size <= ScreenLimits.SNAPSHOT_MAX_NODES)
    val ids = mutableSetOf<Int>()
    val path = ArrayDeque<Int>()
    for (node in nodes) {
        while (path.isNotEmpty() && path.last() != node.parent) path.removeLast()
        require(path.lastOrNull() == node.parent)
        require(ids.add(node.id))
        path.addLast(node.id)
    }
    require(nodes.all { it.labelFor == null || it.labelFor in ids })
    requireDistinctWindows(windows)
}
