package receptor.core.screen

class NodePress<N : Any>(
    private val parent: (N) -> N?,
    private val isClickable: (N) -> Boolean,
    private val click: (N, Boolean) -> Boolean,
) {
    enum class Kind(val durationMs: Long) {
        TAP(60), LONG_TAP(800),
    }

    fun toPressTarget(node: N): N {
        var target = node
        var visitedCount = 1
        while (!isClickable(target)) {
            if (visitedCount >= TAP_ANCESTOR_LIMIT) return node
            val ancestor = parent(target) ?: return node
            target = ancestor
            visitedCount++
        }
        return target
    }

    suspend fun press(node: N, kind: Kind, tap: suspend (N, Long) -> Boolean): Boolean {
        val target = toPressTarget(node)
        if (click(target, kind == Kind.LONG_TAP)) return true
        return tap(node, kind.durationMs)
    }

    private companion object {
        const val TAP_ANCESTOR_LIMIT = 4
    }
}
