package receptor.core.auth

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SignInOutcomeTest {
    @Test
    fun theAuditTextsStayAsShipped() {
        assertEquals(
            listOf("approved", "declined (number did not match)", "declined (no valid fingerprint)", "no answer", "declined", "requested"),
            SignInOutcome.entries.map { it.text },
        )
    }

    @Test
    fun findReadsEachTextBackAndNothingElse() {
        SignInOutcome.entries.forEach { assertEquals(it, SignInOutcome.find(it.text)) }
        assertNull(SignInOutcome.find("denied"))
    }
}
