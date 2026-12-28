package app.receptor.broker

import app.receptor.broker.apps.AppGate
import app.receptor.broker.screen.Find
import app.receptor.broker.screen.ScreenFrame
import receptor.core.cli.CommandFailure
import receptor.core.modules.screen.Bounds
import receptor.core.modules.screen.Node
import receptor.core.modules.screen.NodeFlag
import receptor.core.modules.screen.NodeRef
import receptor.core.modules.screen.Point
import receptor.core.modules.screen.ScreenReply
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ScreenRefreshTest {
    private val pkg = "example.chat"
    private val node = Node(1, null, pkg, Bounds(0, 0, 40, 40), setOf(NodeFlag.VISIBLE), text = "Open")
    private fun frame(vararg nodes: Node) = ScreenFrame(pkg, ScreenReply.Snapshot("fresh", nodes.toList(), emptyList()))

    @Test fun aDifferentFrontAppAfterWaitingRefusesBeforeRecordingUse() = kotlinx.coroutines.runBlocking {
        var recorded = false
        val changed = ScreenFrame("example.other", ScreenReply.Snapshot("new", emptyList(), emptyList()))
        assertFailsWith<CommandFailure> {
            AppGate.completeAdmission(waited = true, revalidate = { changed.requireSameApp(frame(node)) }) { recorded = true }
        }
        assertEquals(false, recorded)
        AppGate.completeAdmission(waited = true, revalidate = { frame(node).requireSameApp(frame(node)) }) { recorded = true }
        assertEquals(true, recorded)
    }

    @Test fun aNewSnapshotAndNodeIdStillReachTheApprovedElement() {
        val fresh = frame(node.copy(id = 2))
        assertEquals(NodeRef("fresh", 2), fresh.toRef(fresh.requireElement(node)))
    }

    @Test fun aPointCannotMoveToAnotherActionDuringApproval() {
        val fresh = frame(node.copy(text = "Delete"))
        assertFailsWith<CommandFailure> { fresh.requirePointTarget(Point(10, 10), node) }
        assertFailsWith<CommandFailure> { fresh.requireElement(node) }
    }

    @Test fun aSwipeThatStaysOnAButtonCanPressIt() {
        val button = node.copy(bounds = Bounds(100, 100, 226, 226), flags = setOf(NodeFlag.VISIBLE, NodeFlag.CLICKABLE))
        val start = Point(110, 160)
        assertEquals(true, frame(button).canPress(start, Point(150, 160), 21))
        assertEquals(true, frame(button).canPress(start, Point(247, 160), 21))
        assertEquals(true, frame(button.copy(flags = setOf(NodeFlag.VISIBLE, NodeFlag.LONG_CLICKABLE))).canPress(start, Point(150, 160), 21))
        assertEquals(true, frame(button, node.copy(id = 2, parent = 1, bounds = button.bounds)).canPress(start, Point(150, 160), 21))
    }

    @Test fun aSwipeThatLeavesTheButtonOrTouchesNoneCannotPressIt() {
        val button = node.copy(bounds = Bounds(100, 100, 226, 226), flags = setOf(NodeFlag.VISIBLE, NodeFlag.CLICKABLE))
        assertEquals(false, frame(button).canPress(Point(110, 160), Point(248, 160), 21))
        assertEquals(false, frame(button).canPress(Point(110, 160), Point(110, 900), 21))
        assertEquals(false, frame(button).canPress(Point(90, 160), Point(150, 160), 21))
        assertEquals(false, frame(button.copy(flags = setOf(NodeFlag.CLICKABLE))).canPress(Point(110, 160), Point(150, 160), 21))
        assertEquals(false, frame(node.copy(bounds = button.bounds)).canPress(Point(110, 160), Point(150, 160), 21))
    }

    @Test fun sameBoundsAndClassDoNotHideTheOnlyMatchingRow() {
        val wrapper = node.copy(id = 2, text = null)
        val current = node.copy(id = 4)
        val selected = Find.element(frame(wrapper, current), node, "n4")
        assertEquals(current, selected.node)
        assertFailsWith<CommandFailure> { Find.element(frame(current, current.copy(id = 5)), node, "n4") }
        assertFailsWith<CommandFailure> { Find.element(frame(node.copy(text = "Delete")), node, "n4") }
    }

    @Test fun aRedactedDumpMatchesTheDisplayedValueButSelectsTheLiveNode() {
        val cached = node.copy(text = "•••")
        val live = node.copy(hint = "Action")
        val hidden = live.copy(id = 3, flags = emptySet())
        val selection = Find.element(frame(live, hidden), cached, "n1") { it.copy(text = "•••", hint = null) }
        assertEquals(live, selection.node)
    }
}
