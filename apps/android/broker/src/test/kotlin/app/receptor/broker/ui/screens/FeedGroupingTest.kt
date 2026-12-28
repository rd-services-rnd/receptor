package app.receptor.broker.ui.screens

import app.receptor.broker.activity.ActivityFeed.Kind
import app.receptor.broker.activity.ActivityFeed.Line
import app.receptor.broker.activity.ActivityFeed.Step
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import app.receptor.broker.ui.screens.activity.groupFeed

class FeedGroupingTest {
    private fun exec(at: Long, exit: String, kind: Kind = Kind.SHELL) = Line(
        kind, at, "a", "Agent", "Ran code", command = "cmd $at", exit = exit,
        isPlainExec = true, worthALook = exit != "exit 0",
    )

    private fun itemsOf(vararg lines: Line) = groupFeed(lines.toList()).single().items

    @Test fun `plain shell commands in a row collapse into one item`() {
        val items = itemsOf(exec(3_000, "exit 0"), exec(2_000, "exit 0"), exec(1_000, "exit 0"))
        assertEquals(1, items.size)
        assertEquals(3, items.single().execs.size)
    }

    @Test fun `a collapsed group counts the shell commands that failed`() {
        val item = itemsOf(exec(3_000, "exit 0"), exec(2_000, "exit 2"), exec(1_000, "exit 1")).single()
        assertEquals(2, item.failedExecCount)
    }

    @Test fun `a group of shell commands that all passed has no failures`() {
        val item = itemsOf(exec(2_000, "exit 0"), exec(1_000, "exit 0")).single()
        assertEquals(0, item.failedExecCount)
    }

    @Test fun `receptor commands collapse with each other but never with code`() {
        val items = itemsOf(
            exec(4_000, "exit 0", Kind.COMMAND), exec(3_000, "exit 0", Kind.COMMAND),
            exec(2_000, "exit 0", Kind.SHELL), exec(1_000, "exit 0", Kind.SHELL),
        )
        assertEquals(listOf(Kind.COMMAND, Kind.SHELL), items.map { it.line.kind })
        assertEquals(listOf(2, 2), items.map { it.execs.size })
    }

    @Test fun `a run that failed with nothing saying so gets a failed line, and one that passed gets none`() {
        assertTrue(itemsOf(exec(1_000, "exit 2")).single().hasUnsaidFailure)
        assertTrue(itemsOf(exec(1_000, "exit 2", Kind.COMMAND)).single().hasUnsaidFailure)
        assertFalse(itemsOf(exec(1_000, "exit 0")).single().hasUnsaidFailure)
        assertFalse(itemsOf(exec(1_000, "exit 0").copy(exit = null)).single().hasUnsaidFailure)
    }

    @Test fun `a failure already said in words gets no second failed line`() {
        val refused = Line(Kind.REFUSED, 1_000, "a", "Agent", "Couldn't send a text", "You said no", command = "receptor sms send", exit = "exit 77")
        assertFalse(itemsOf(refused).single().hasUnsaidFailure)
        assertFalse(itemsOf(exec(2_000, "exit 0"), exec(1_000, "exit 1")).single().hasUnsaidFailure)
        val stopped = Line(Kind.JOB, 1_000, "a", "Agent", "Ran 4 steps", "Stopped at step 2", command = "sh job.sh", exit = "exit 1",
            steps = listOf(Step("Read the screen", "receptor screen", true, null), Step("Couldn't tap Send", "receptor tap", false, "Not on screen")))
        assertFalse(itemsOf(stopped).single().hasUnsaidFailure)
    }

    @Test fun `runs by another agent or after a long gap stay apart within one day`() {
        val other = exec(2_000, "exit 0").copy(actor = "b", who = "Other")
        assertEquals(listOf(1, 1, 1), itemsOf(exec(3_000, "exit 0"), other, exec(1_000, "exit 0")).map { it.execs.size.coerceAtLeast(1) })
        assertEquals(2, itemsOf(exec(400_000, "exit 0"), exec(100_000, "exit 0")).size)
        assertEquals(1, itemsOf(exec(399_999, "exit 0"), exec(100_000, "exit 0")).size)
    }

    @Test fun `each day holds its own lines and says when its newest was`() {
        val dayMs = 86_400_000L
        val days = groupFeed(listOf(exec(3 * dayMs, "exit 0"), exec(dayMs, "exit 0")))
        assertEquals(listOf(3 * dayMs, dayMs), days.map { it.at })
        assertEquals(listOf(1, 1), days.map { it.items.size })
    }

    @Test fun `an item keeps the entry numbers of its repeats and its steps`() {
        val read = Line(Kind.READ, 2_000, "a", "Agent", "Read a file", seq = 8)
        assertEquals(listOf(8L, 6L), itemsOf(read, read.copy(at = 1_000, seq = 6)).single().entrySeqs)
        val job = Line(Kind.JOB, 1_000, "a", "Agent", "Ran 2 steps", seq = 1, steps = listOf(Step("One", "", true, null, 2), Step("Two", "", true, null, 3)))
        assertEquals(listOf(1L, 2L, 3L), itemsOf(job).single().entrySeqs)
    }
}
