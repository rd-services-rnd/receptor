package receptor.core.agents

import kotlin.test.Test
import kotlin.test.assertEquals
import receptor.core.connect.FirstQuestion

class PhoneToAskTest {
    private val own = ConnectedPhone("pixel", "Pixel 9", lastSeenAtMs = 1, isThisPhone = true)
    private val other = ConnectedPhone("iphone", "iPhone", lastSeenAtMs = null)

    private fun find(vararg phones: ConnectedPhone, isSignedIn: Boolean = true) =
        PhoneToAsk.find(AgentPhonesReply.Answered(listOf(ConnectedAgent("a", "claude.ai", isSignedIn, phones.toList()))), "claude.ai")

    @Test fun `one phone keeps the ordinary question`() {
        assertEquals(PhoneToAsk.OnlyPhone, find(own))
        assertEquals(FirstQuestion.RECENT_PETS.prompt, FirstQuestion.RECENT_PETS.toPrompt(find(own)))
    }

    @Test fun `a second phone makes the question name this one even while the other sleeps`() {
        val phone = find(own, other)
        assertEquals(PhoneToAsk.Named("On my Pixel 9", "on my Pixel 9"), phone)
        assertEquals(
            listOf(
                "Use Receptor to find recent photos of cats or dogs on my Pixel 9.",
                "Use Receptor to check my step counts on my Pixel 9. Have I been averaging 10,000 steps a day recently?",
                "Use Receptor to analyse screen time on my Pixel 9 and give me tips to reduce it.",
                "Help me set up Receptor on my Pixel 9. Ask what I'd like help with, then suggest up to three things I could turn on.",
            ),
            FirstQuestion.entries.map { it.toPrompt(phone) },
        )
    }

    @Test fun `a signed-out phone does not count`() = assertEquals(PhoneToAsk.OnlyPhone, find(own, other.copy(isSignedOut = true)))

    @Test fun `a name the owner chose is quoted in the question sent to the AI app`() =
        assertEquals("on the phone called 'Work phone'", (find(own.copy(name = "Work phone"), other) as PhoneToAsk.Named).phrase)

    @Test fun `two phones with one name are told apart by their handles`() =
        assertEquals(PhoneToAsk.Named("On Pixel 9 (pixel)", "on my Pixel 9 (pixel)"), find(own, other.copy(name = "Pixel 9")))

    @Test fun `a connection without this phone is not guessed at`() = assertEquals(PhoneToAsk.NotIdentified, find(other))

    @Test fun `a relay that cannot list phones keeps the ordinary question`() {
        assertEquals(PhoneToAsk.OnlyPhone, PhoneToAsk.find(AgentPhonesReply.Unsupported, "claude.ai"))
        assertEquals(PhoneToAsk.OnlyPhone, PhoneToAsk.find(null, "claude.ai"))
    }
}
