package app.receptor.broker.approval

import app.receptor.broker.R
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import receptor.core.connect.SetupEnding

class RequestResultTest {
    private val getText = { id: Int, args: List<Any> -> "$id $args" }

    @Test fun `a lock screen that hides details never names who asked`() {
        val result = RequestResult.buildRanOut("Example Agent")

        assertEquals("${R.string.approval_ran_out_unnamed} []", result.toText(isDetailHidden = true, getText))
        assertEquals("${R.string.approval_ran_out} [Example Agent]", result.toText(isDetailHidden = false, getText))
        assertEquals("${R.string.approval_ran_out_unnamed} []", RequestResult.buildRanOut(null).toText(isDetailHidden = false, getText))
        assertEquals("${R.string.approval_ran_out_heading_unnamed} []", result.toHeading(isDetailHidden = true, getText))
        assertEquals("${R.string.approval_ran_out_heading} [Example Agent]", result.toHeading(isDetailHidden = false, getText))
    }

    @Test fun `a request to add this phone is not blamed on the app`() {
        val result = RequestResult.buildRanOut("Claude", isAddition = true)

        assertEquals("${R.string.approval_ran_out_addition} []", result.toHeading(isDetailHidden = false, getText))
        assertEquals("${R.string.approval_ran_out_addition} []", result.toText(isDetailHidden = false, getText))
        assertEquals("${R.string.approval_ran_out_heading_unnamed} []", result.toHeading(isDetailHidden = true, getText))
    }

    @Test fun `an answer reads the same on a private lock screen`() {
        val result = RequestResult(R.string.approval_toast_approved)

        assertEquals(result.toText(isDetailHidden = false, getText), result.toText(isDetailHidden = true, getText))
    }

    @Test fun `the next request is the first other one with time left`() {
        val current = buildRequest("current", endsAt = 10)
        val expired = buildRequest("expired", endsAt = 10)
        val waiting = buildRequest("waiting", endsAt = 20)

        assertEquals(waiting, findNextRequest(listOf(current, expired, waiting), "current", nowMs = 10))
        assertNull(findNextRequest(listOf(current, expired), "current", nowMs = 10))
    }

    @Test fun `a request that ran out while on screen says so once it has been removed`() {
        val ended = Approvals.Ended("Title", "Example Agent", at = 0, outcome = Approvals.Ended.Outcome.RAN_OUT)
        val declined = Approvals.Ended("Title", "Example Agent", at = 0, outcome = Approvals.Ended.Outcome.DECLINED)

        assertTrue(hasRanOut(request = null, ended, wasOnScreen = true, nowMs = 10))
        assertFalse(hasRanOut(request = null, ended, wasOnScreen = false, nowMs = 10))
        assertFalse(hasRanOut(request = null, declined, wasOnScreen = true, nowMs = 10))
    }

    @Test fun `an open request runs out at its deadline`() {
        val request = buildRequest("current", endsAt = 10)

        assertFalse(hasRanOut(request, ended = null, wasOnScreen = true, nowMs = 9))
        assertTrue(hasRanOut(request, ended = null, wasOnScreen = true, nowMs = 10))
    }

    private fun buildRequest(id: String, endsAt: Long) = Approvals.Request(
        id = id, kind = Approvals.Kind.ALWAYS, connectionId = "c", who = "Example Agent", title = "Title", band = null,
        description = null, action = "", provenance = null, why = null, timeoutMs = endsAt, createdAt = 0,
    )

    @Test fun `every ending but an approval is told`() {
        val endings = Approvals.Ended.Outcome.entries.associateWith { it.toSetupEnding() }

        assertEquals(
            mapOf(
                Approvals.Ended.Outcome.RAN_OUT to SetupEnding.RAN_OUT,
                Approvals.Ended.Outcome.APPROVED to null,
                Approvals.Ended.Outcome.WRONG_NUMBER to SetupEnding.WRONG_NUMBER,
                Approvals.Ended.Outcome.DECLINED to SetupEnding.REFUSED,
            ),
            endings,
        )
    }

    @Test fun `a wrong number ends apart from a deliberate no`() {
        assertEquals(Approvals.Ended.Outcome.WRONG_NUMBER, Approvals.Ended.Outcome.of(Approvals.Reply(false, pickedNumber = "42"), isTimedOut = false))
        assertEquals(Approvals.Ended.Outcome.DECLINED, Approvals.Ended.Outcome.of(Approvals.Reply(false), isTimedOut = false))
        assertEquals(Approvals.Ended.Outcome.APPROVED, Approvals.Ended.Outcome.of(Approvals.Reply(true, pickedNumber = "42"), isTimedOut = false))
        assertEquals(Approvals.Ended.Outcome.RAN_OUT, Approvals.Ended.Outcome.of(Approvals.Reply(false), isTimedOut = true))
    }
}
