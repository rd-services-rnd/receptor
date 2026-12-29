package receptor.core.connect

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import receptor.core.abilities.AbilityId

class FirstQuestionTest {
    private val failures = mutableListOf<String>()

    @Test fun `questions come in the owner's order, each with the prompt for the AI app`() {
        assertEquals(
            listOf(
                "Find recent photos of cats or dogs in my gallery" to "Use Receptor to find recent photos of cats or dogs in my gallery.",
                "Have I been hitting 10k steps on average recently?" to "Use Receptor to check whether I've been averaging 10,000 steps a day recently.",
                "Analyse my screen time and give me tips to reduce it" to "Use Receptor to analyse my screen time and give me tips to reduce it.",
            ),
            FirstQuestion.listOffered(AbilityId.entries.toSet()).map { it.title to it.prompt },
        )
    }

    @Test fun `a phone is offered only the questions it can answer`() {
        assertEquals(listOf(FirstQuestion.RECENT_PETS), FirstQuestion.listOffered(setOf(AbilityId.FILES, AbilityId.CONTACTS)))
        assertTrue(FirstQuestion.listOffered(setOf(AbilityId.CONTACTS)).isEmpty())
    }

    @Test fun `help me choose turns nothing on`() {
        assertNull(FirstQuestion.HELP_ME_CHOOSE.ability)
        assertEquals("Help me set up Receptor. Ask what I'd like help with, then suggest up to three things I could turn on.", FirstQuestion.HELP_ME_CHOOSE.prompt)
    }

    @Test fun `a stored question reads back, and an unknown one is logged and dropped`() {
        assertEquals(listOf("recent_pets", "recent_steps", "screen_time", "help_me_choose"), FirstQuestion.entries.map { it.key })
        FirstQuestion.entries.forEach { assertEquals(it, FirstQuestion.parse(it.key, failures::add)) }
        assertNull(FirstQuestion.parse(null, failures::add))
        assertTrue(failures.isEmpty())
        assertNull(FirstQuestion.parse("same_job", failures::add))
        assertEquals(listOf("Unknown first question"), failures)
    }
}
