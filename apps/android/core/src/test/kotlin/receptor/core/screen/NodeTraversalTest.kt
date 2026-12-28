package receptor.core.screen

import receptor.core.screen.NodeTraversal.Next
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NodeTraversalTest {
    private data class Node(val id: Int, val children: List<Node?> = emptyList())

    private val traversal = NodeTraversal<Node>({ it.children.size }, { node, index -> node.children[index] })
    private val roots = listOf(Node(1, listOf(Node(2, listOf(Node(3))), null, Node(4))), Node(5))

    private fun visit(next: (Node, Int) -> Next): List<String> =
        buildList { traversal.visit(roots) { node, depth -> add("${node.id}:$depth"); next(node, depth) } }

    @Test fun visitsParentsBeforeChildrenAndPassesOverMissingOnes() {
        assertEquals(listOf("1:0", "2:1", "3:2", "4:1", "5:0"), visit { _, depth -> Next.Children(depth + 1) })
    }

    @Test fun aNodeThatKeepsItsDepthPassesItToItsChildren() {
        assertEquals(listOf("1:0", "2:0", "3:0", "4:0", "5:0"), visit { _, depth -> Next.Children(depth) })
    }

    @Test fun skippingLeavesOutOneBranchAndStoppingEndsTheWalk() {
        assertEquals(listOf("1:0", "2:1", "4:1", "5:0"), visit { node, depth -> if (node.id == 2) Next.Skip else Next.Children(depth + 1) })
        assertEquals(listOf("1:0", "2:1"), visit { node, depth -> if (node.id == 2) Next.Stop else Next.Children(depth + 1) })
    }

    @Test fun findsTheFirstMatchInWalkingOrder() {
        assertEquals(3, traversal.find(roots) { it.id > 2 }?.id)
        assertNull(traversal.find(roots) { it.id > 5 })
    }
}
