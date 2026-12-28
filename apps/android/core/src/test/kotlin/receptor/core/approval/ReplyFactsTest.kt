package receptor.core.approval

import receptor.core.policy.Answer
import kotlin.test.Test
import kotlin.test.assertEquals

class ReplyFactsTest {
    private val unanswered = ReplyFacts(
        isApproved = false,
        isSigned = false,
        isAnsweredByOwner = false,
        isPauseAsked = false,
        isReceptorPaused = false,
        isAgentPaused = false,
    )
    private val declinedByOwner = unanswered.copy(isAnsweredByOwner = true)
    private val signedApproval = declinedByOwner.copy(isApproved = true, isSigned = true)

    @Test fun `an approval with a valid fingerprint signature is approved`() {
        assertEquals(Answer.APPROVED, signedApproval.toAnswer())
    }

    @Test fun `an approval without a valid fingerprint signature is declined`() {
        assertEquals(Answer.DECLINED, signedApproval.copy(isSigned = false).toAnswer())
    }

    @Test fun `a signature on a reply that doesn't approve is not an approval`() {
        assertEquals(Answer.DECLINED, declinedByOwner.copy(isSigned = true).toAnswer())
    }

    @Test fun `a decline by the owner is declined`() {
        assertEquals(Answer.DECLINED, declinedByOwner.toAnswer())
    }

    @Test fun `a request that ran out is no answer`() {
        assertEquals(Answer.NO_ANSWER, unanswered.toAnswer())
    }

    @Test fun `a pause tapped on the request is paused, not declined`() {
        assertEquals(Answer.PAUSED, declinedByOwner.copy(isPauseAsked = true).toAnswer())
    }

    @Test fun `a request closed because Receptor was paused is paused, not declined`() {
        assertEquals(Answer.PAUSED, declinedByOwner.copy(isReceptorPaused = true).toAnswer())
    }

    @Test fun `a request ended because its agent was paused is paused, not no answer`() {
        assertEquals(Answer.PAUSED, unanswered.copy(isAgentPaused = true).toAnswer())
    }

    @Test fun `a pause wins over a signed approval`() {
        assertEquals(Answer.PAUSED, signedApproval.copy(isPauseAsked = true).toAnswer())
        assertEquals(Answer.PAUSED, signedApproval.copy(isReceptorPaused = true).toAnswer())
        assertEquals(Answer.PAUSED, signedApproval.copy(isAgentPaused = true).toAnswer())
    }
}
