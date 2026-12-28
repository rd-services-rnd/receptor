package receptor.core.screen

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.test.runTest

class NodePressSnapshotTest {
    private data class Node(val id: Int, val clickable: Boolean, val succeeds: Boolean, val parent: Node?)
    private enum class Use { TAP, LONG_TAP }

    @Test fun `a press goes to the nearest of four elements that takes clicks, then falls back to a tap`() = runTest {
        for (length in 1..8) for (mask in 0 until (1 shl length)) for (successMask in listOf(0, mask, mask.inv())) {
            val node = (length - 1 downTo 0).fold(null as Node?) { parent, id ->
                Node(id, mask and (1 shl id) != 0, successMask and (1 shl id) != 0, parent)
            }!!
            for (use in Use.entries) for (tapSucceeds in listOf(false, true)) {
                assertEquals(toExpectedPress(node, use, tapSucceeds), press(node, use, tapSucceeds))
            }
        }
    }

    private suspend fun press(node: Node, use: Use, tapSucceeds: Boolean): String {
        val actions = mutableListOf<String>()
        val press = NodePress<Node>({ it.parent }, { it.clickable }) { target, isLong ->
            actions += "${if (isLong) "long" else "click"}:${target.id}"
            target.succeeds
        }
        val kind = when (use) {
            Use.TAP -> NodePress.Kind.TAP
            Use.LONG_TAP -> NodePress.Kind.LONG_TAP
        }
        val result = press.press(node, kind) { target, durationMs ->
            actions += "tap:${target.id}:$durationMs"
            tapSucceeds
        }
        return "$actions:$result"
    }

    private fun toExpectedPress(node: Node, use: Use, tapSucceeds: Boolean): String {
        val actions = mutableListOf<String>()
        val target = generateSequence(node) { it.parent }.take(4).firstOrNull { it.clickable } ?: node
        actions += "${if (use == Use.LONG_TAP) "long" else "click"}:${target.id}"
        if (target.succeeds) return "$actions:true"
        actions += "tap:${node.id}:${if (use == Use.LONG_TAP) 800 else 60}"
        return "$actions:$tapSucceeds"
    }
}
