package receptor.core.connect

import kotlin.test.Test
import kotlin.test.assertEquals

class QuestionStepTest {
    private fun decide(question: FirstQuestion?, hasAccess: Boolean = false, hasEnoughDays: Boolean? = null, visit: Int = 1) =
        QuestionStep.decide(question, hasAccess, hasEnoughDays?.let { DaysCheck(1, it) }, visit)

    @Test fun `no question, or help choosing one, needs nothing turned on`() {
        assertEquals(QuestionStep.READY, decide(null))
        assertEquals(QuestionStep.READY, decide(FirstQuestion.HELP_ME_CHOOSE))
    }

    @Test fun `every other question asks for its access first`() {
        for (question in FirstQuestion.entries - FirstQuestion.HELP_ME_CHOOSE) assertEquals(QuestionStep.GIVE_ACCESS, decide(question))
    }

    @Test fun `photos and screen time are ready once access is given`() {
        for (question in listOf(FirstQuestion.RECENT_PETS, FirstQuestion.SCREEN_TIME)) {
            assertEquals(QuestionStep.READY, decide(question, hasAccess = true))
        }
    }

    @Test fun `steps are counted before the owner leaves for the AI app`() {
        assertEquals(QuestionStep.CHECK_DAYS, decide(FirstQuestion.RECENT_STEPS, hasAccess = true))
        assertEquals(QuestionStep.TOO_FEW_DAYS, decide(FirstQuestion.RECENT_STEPS, hasAccess = true, hasEnoughDays = false))
        assertEquals(QuestionStep.READY, decide(FirstQuestion.RECENT_STEPS, hasAccess = true, hasEnoughDays = true))
    }

    @Test fun `too few days are counted again when the owner comes back, and enough days are not`() {
        assertEquals(QuestionStep.CHECK_DAYS, decide(FirstQuestion.RECENT_STEPS, hasAccess = true, hasEnoughDays = false, visit = 2))
        assertEquals(QuestionStep.READY, decide(FirstQuestion.RECENT_STEPS, hasAccess = true, hasEnoughDays = true, visit = 2))
    }

    @Test fun `access taken away again is asked for again`() {
        assertEquals(QuestionStep.GIVE_ACCESS, decide(FirstQuestion.RECENT_STEPS, hasAccess = false, hasEnoughDays = true))
    }
}
