package receptor.core.problems

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ProblemTrackerTest {
    private val unlinked = OwnerProblem(ProblemConcern.PHONE_NOT_LINKED)
    private val claude = OwnerProblem(ProblemConcern.AGENT_SIGNED_OUT, "claude")
    private val codex = OwnerProblem(ProblemConcern.AGENT_SIGNED_OUT, "codex")
    private val nothing = ProblemTracker.Update(emptySet(), emptySet())

    private fun tracker(record: ProblemRecord = ProblemRecord()) = ProblemTracker(record, startedAtMs = 0, settleMs = 100)

    private fun show(concern: ProblemConcern) = ProblemTracker.Update(setOf(concern), emptySet())

    private fun clear(concern: ProblemConcern) = ProblemTracker.Update(emptySet(), setOf(concern))

    @Test fun `a problem is shown once, after it has lasted`() {
        val tracker = tracker()
        assertEquals(nothing, tracker.update(setOf(unlinked), 1_000))
        assertEquals(nothing, tracker.update(setOf(unlinked), 1_099))
        assertEquals(show(ProblemConcern.PHONE_NOT_LINKED), tracker.update(setOf(unlinked), 1_100))
        assertEquals(nothing, tracker.update(setOf(unlinked), 5_000))
    }

    @Test fun `a problem that goes away before it settles is never shown`() {
        val tracker = tracker()
        tracker.update(setOf(unlinked), 1_000)
        assertEquals(nothing, tracker.update(emptySet(), 1_050))
        assertEquals(nothing, tracker.update(setOf(unlinked), 1_110))
    }

    @Test fun `a fixed problem clears at once and one that comes straight back stays quiet`() {
        val tracker = tracker(ProblemRecord(told = setOf(unlinked)))
        assertEquals(clear(ProblemConcern.PHONE_NOT_LINKED), tracker.update(emptySet(), 1_000))
        assertEquals(nothing, tracker.update(setOf(unlinked), 1_050))
        assertEquals(nothing, tracker.update(setOf(unlinked), 2_000))
    }

    @Test fun `a problem that returns after it was really fixed is shown again`() {
        val tracker = tracker(ProblemRecord(told = setOf(unlinked)))
        tracker.update(emptySet(), 1_000)
        tracker.update(emptySet(), 1_100)
        assertTrue(tracker.record.told.isEmpty())
        tracker.update(setOf(unlinked), 2_000)
        assertEquals(show(ProblemConcern.PHONE_NOT_LINKED), tracker.update(setOf(unlinked), 2_100))
    }

    @Test fun `a restart neither repeats nor clears a problem before the first readings settle`() {
        val tracker = tracker(ProblemRecord(told = setOf(unlinked)))
        assertEquals(nothing, tracker.update(emptySet(), 10))
        assertEquals(nothing, tracker.update(setOf(unlinked), 60))
        assertEquals(nothing, tracker.update(setOf(unlinked), 500))
    }

    @Test fun `a second agent shows its concern again and one agent coming back clears it`() {
        val tracker = tracker(ProblemRecord(told = setOf(claude)))
        tracker.update(setOf(claude, codex), 1_000)
        assertEquals(show(ProblemConcern.AGENT_SIGNED_OUT), tracker.update(setOf(claude, codex), 1_100))
        assertEquals(clear(ProblemConcern.AGENT_SIGNED_OUT), tracker.update(setOf(codex), 1_200))
    }

    @Test fun `waiting starts over after readings were skipped`() {
        val tracker = tracker()
        tracker.update(setOf(unlinked), 1_000)
        tracker.forgetUnsettled()
        assertEquals(nothing, tracker.update(setOf(unlinked), 1_100))
    }

    @Test fun `a dismissed problem is never shown and is forgotten once it ends`() {
        val tracker = tracker()
        tracker.dismiss(claude)
        assertEquals(nothing, tracker.update(setOf(claude), 1_000))
        assertEquals(nothing, tracker.update(setOf(claude), 2_000))
        assertEquals(setOf(claude), tracker.record.dismissed)
        tracker.update(emptySet(), 3_000)
        tracker.update(emptySet(), 3_100)
        assertEquals(ProblemRecord(), tracker.record)
    }

    @Test fun `the record keeps its stored form`() {
        val record = ProblemRecord(told = setOf(claude, unlinked), dismissed = setOf(claude))
        val stored = """{"told":[{"concern":"agent_signed_out","subject":"claude"},{"concern":"phone_not_linked","subject":""}],"dismissed":[{"concern":"agent_signed_out","subject":"claude"}]}"""
        assertEquals(stored, record.toStored())
        assertEquals(record, ProblemRecord.parse(stored) { error(it) })
    }

    @Test fun `stored concerns and notification numbers never move`() {
        assertEquals(
            mapOf(
                "phone_not_linked" to 44, "connection_stopped" to 45, "agent_signed_out" to 46, "android_access_off" to 47,
                "module_blocked" to 48, "activity_changed" to 49, "usage_limit" to 50,
            ),
            ProblemConcern.entries.associate { it.stored to it.notificationId },
        )
    }

    @Test fun `unknown concerns are left out and unreadable records start empty`() {
        val failures = mutableListOf<String>()
        assertEquals(ProblemRecord(), ProblemRecord.parse(null, failures::add))
        assertEquals(ProblemRecord(), ProblemRecord.parse("""{"told":[{"concern":"future"}]}""", failures::add))
        assertTrue(failures.isEmpty())
        assertEquals(ProblemRecord(), ProblemRecord.parse("not json", failures::add))
        assertEquals(listOf("Invalid stored problems"), failures)
    }
}
