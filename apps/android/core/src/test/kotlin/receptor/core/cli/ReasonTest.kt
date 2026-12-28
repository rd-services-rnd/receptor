package receptor.core.cli

import receptor.core.constantNamesFollowingKeys
import receptor.core.Exit
import kotlin.test.Test
import kotlin.test.assertEquals

class ReasonTest {
    @Test
    fun `a refusal carries the reason's name and exit code`() {
        val failure = Reasons.fail(Reason.NO_ANSWER, "No answer.", "Try later.")
        assertEquals(listOf<Any?>(Exit.RETRY_LATER, "No answer.", "no-answer", "Try later."), listOf(failure.code, failure.message, failure.reason, failure.hint))
    }

    @Test
    fun `stored reason names are found again and unknown ones are not`() {
        assertEquals(Reason.ABILITY_OFF, Reason.find("ability-off"))
        assertEquals(null, Reason.find("something-new"))
        assertEquals(null, Reason.find(null))
    }

    @Test
    fun `each constant is named after its stored name, so a branch reads as the name it matches`() {
        assertEquals(constantNamesFollowingKeys(Reason.entries) { it.key }, Reason.entries.map { it.name })
    }
}
