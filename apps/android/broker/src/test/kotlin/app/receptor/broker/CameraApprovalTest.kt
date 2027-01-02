package app.receptor.broker

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import receptor.core.audit.AuditAction
import receptor.core.cli.Description
import receptor.core.cli.Tier
import receptor.core.policy.Answer
import receptor.core.policy.CameraSessions
import receptor.core.policy.ConfirmRequest
import receptor.core.policy.RequestKind

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class CameraApprovalTest : ApprovalsFixture() {
    private val camera = ConfirmRequest(
        "agent", "Example", Tier.OUTBOUND, "receptor cam photo", null,
        RequestKind.STEP, Description("Use your camera"), startsCamera = true,
    )

    @Test fun theQuestionRunsOutAndRecordsTheMissBeforeTheCameraCallEnds() = runTest {
        val approvals = buildApprovals(confirmTimeoutMs = CameraSessions.CALL_MS)
        val answer = withTimeout(CameraSessions.CALL_MS) { approvals.confirm(camera) }
        assertEquals(Answer.NO_ANSWER, answer)
        assertEquals(CameraSessions.APPROVAL_MS, testScheduler.currentTime)
        assertEquals(AuditAction.CONFIRM, auditEntries.single().first)
        assertEquals("no answer", auditEntries.single().third)
        assertEquals("agent", missedNotices.single().first)
    }

    @Test fun onlyTheCameraQuestionKeepsTheReservation() = runTest {
        var ends = 0
        val approvals = buildApprovals(endCamera = { ends++ })
        val answer = async { approvals.confirm(camera) }
        testScheduler.runCurrent()
        val question = approvals.pending().single()
        assertEquals("Example wants to use your camera", question.title)
        assertTrue(question.startsCamera)
        assertEquals(0, ends)
        approvals.answer(question.id, app.receptor.broker.approval.Approvals.Reply(true, signature = byteArrayOf(1)))
        assertEquals(Answer.APPROVED, answer.await())
        assertEquals(1, auditEntries.size)
        approvals.confirm(camera.copy(startsCamera = false, action = "view other", viewPath = "other", description = null))
        assertEquals(1, ends)
    }
}
