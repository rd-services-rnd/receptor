package receptor.core.screen

class NodeTraversal<N : Any>(
    private val childCount: (N) -> Int,
    private val childAt: (N, Int) -> N?,
) {
    sealed interface Next {
        data class Children(val depth: Int) : Next
        data object Skip : Next
        data object Stop : Next
    }

    fun visit(roots: List<N>, visitor: (N, Int) -> Next) {
        fun walk(node: N, depth: Int): Boolean {
            when (val next = visitor(node, depth)) {
                Next.Skip -> return true
                Next.Stop -> return false
                is Next.Children -> for (index in 0 until childCount(node)) {
                    val child = childAt(node, index) ?: continue
                    if (!walk(child, next.depth)) return false
                }
            }
            return true
        }
        for (root in roots) if (!walk(root, 0)) return
    }

    fun find(roots: List<N>, matches: (N) -> Boolean): N? {
        var found: N? = null
        visit(roots) { node, depth ->
            if (matches(node)) {
                found = node
                Next.Stop
            } else Next.Children(depth + 1)
        }
        return found
    }
}
