package receptor.core.agents

import kotlin.test.Test
import kotlin.test.assertEquals

class AddPhoneStepTest {
    private val pixel = ConnectedPhone("pixel", "Pixel", 1L)
    private val iphone = ConnectedPhone("iphone", "iPhone", 2L)
    private val here = ConnectedPhone("pixel-2", "Pixel", 3L, isThisPhone = true)

    private fun claude(vararg phones: ConnectedPhone, isSignedIn: Boolean = true, id: String = "a") =
        ConnectedAgent(id, CLAUDE, isSignedIn, phones.toList())

    private fun decide(vararg agents: ConnectedAgent) = AddPhoneStep.decide(AgentPhonesReply.Answered(agents.toList()), CLAUDE)

    @Test fun `an app with no connection is added as usual`() {
        assertEquals(AddPhoneStep.AddAgent, decide())
        assertEquals(AddPhoneStep.AddAgent, decide(claude(pixel).copy(appHost = "chatgpt.com")))
    }

    @Test fun `a server that can't list apps keeps the usual page`() {
        assertEquals(AddPhoneStep.AddAgent, AddPhoneStep.decide(AgentPhonesReply.Unsupported, CLAUDE))
        assertEquals(AddPhoneStep.AddAgent, AddPhoneStep.decide(AgentPhonesReply.Refused(AgentPhonesRefusal.NOT_LINKED), CLAUDE))
    }

    @Test fun `a failed check never claims the app is missing`() {
        assertEquals(AddPhoneStep.CheckFailed, AddPhoneStep.decide(AgentPhonesReply.Unclear, CLAUDE))
        assertEquals(AddPhoneStep.CheckFailed, AddPhoneStep.decide(AgentPhonesReply.Refused(AgentPhonesRefusal.TRY_LATER), CLAUDE))
    }

    @Test fun `a phone already on the connection carries on`() {
        val agent = claude(pixel, here)
        assertEquals(AddPhoneStep.Resume(agent), decide(agent))
    }

    @Test fun `a connection waiting for a phone offers only to add this one`() {
        val agent = claude()
        assertEquals(AddPhoneStep.Waiting(agent), decide(agent))
        val signedOutHere = claude(here.copy(isSignedOut = true))
        assertEquals(AddPhoneStep.Waiting(signedOutHere), decide(signedOutHere))
    }

    @Test fun `one other phone is a possible reinstall only when the server hints it`() {
        val hinted = pixel.copy(mayBeReplaced = true)
        assertEquals(AddPhoneStep.MaybeSamePhone(claude(hinted), hinted), decide(claude(hinted)))
        assertEquals(AddPhoneStep.AnotherPhone(claude(pixel), pixel), decide(claude(pixel)))
    }

    @Test fun `a phone that may be this one is asked about however many phones there are, and only those are listed`() {
        val hinted = iphone.copy(mayBeReplaced = true)
        val alsoHinted = pixel.copy(device = "pixel-3", name = "Work phone", mayBeReplaced = true)
        assertEquals(AddPhoneStep.MaybeOneOfPhones(claude(pixel, hinted), listOf(hinted)), decide(claude(pixel, hinted)))
        assertEquals(AddPhoneStep.MaybeOneOfPhones(claude(hinted, pixel, alsoHinted), listOf(hinted, alsoHinted)), decide(claude(hinted, pixel, alsoHinted)))
        assertEquals(AddPhoneStep.SeveralPhones(claude(pixel, iphone)), decide(claude(pixel, iphone)))
    }

    @Test fun `a row shows one name, and phones that share one show the name each was given on the account`() {
        val twins = claude(here, pixel, pixel.copy(device = "pixel-3", name = "PIXEL"), iphone)
        assertEquals(listOf("pixel", "pixel-3", "iPhone"), twins.others.map { it.rowName })
        assertEquals(listOf("Work phone"), claude(pixel.copy(name = "Work phone")).others.map { it.rowName })
    }

    @Test fun `phones that share a name are told apart wherever they are named`() {
        assertEquals(listOf("Pixel (pixel)", "Pixel (pixel-3)", "iPhone"), claude(here, pixel, pixel.copy(device = "pixel-3"), iphone).others.map { it.label })
        assertEquals(listOf("Pixel"), claude(here, pixel).others.map { it.label })
    }

    @Test fun `a name the owner chose is quoted wherever it is shown`() {
        val work = pixel.copy(name = "Work phone")
        assertEquals(listOf("“Work phone”"), claude(work).others.map { it.label })
        assertEquals(listOf("“Work phone” (pixel)", "“Work phone” (pixel-3)"), claude(work, work.copy(device = "pixel-3")).others.map { it.label })
    }

    @Test fun `saying the app is already added never leads to connecting it again on a guess`() {
        fun recheck(reply: AgentPhonesReply<List<ConnectedAgent>>) = AddPhoneStep.decide(reply, CLAUDE, saysAdded = true)
        assertEquals(AddPhoneStep.NotOnAccount, recheck(AgentPhonesReply.Answered(emptyList())))
        assertEquals(AddPhoneStep.CheckFailed, recheck(AgentPhonesReply.Refused(AgentPhonesRefusal.NOT_LINKED)))
        assertEquals(AddPhoneStep.AddInAgents, recheck(AgentPhonesReply.Unsupported))
        assertEquals(AddPhoneStep.AnotherPhone(claude(pixel), pixel), recheck(AgentPhonesReply.Answered(listOf(claude(pixel)))))
        assertEquals(AddPhoneStep.Reconnect, recheck(AgentPhonesReply.Answered(listOf(claude(pixel, isSignedIn = false)))))
    }

    @Test fun `only a broken connection asks to connect again`() {
        assertEquals(AddPhoneStep.Reconnect, decide(claude(pixel, isSignedIn = false)))
        assertEquals(AddPhoneStep.AnotherPhone(claude(pixel), pixel), decide(claude(pixel), claude(iphone, isSignedIn = false, id = "b")))
    }

    @Test fun `two connections to one app are never chosen between`() {
        assertEquals(AddPhoneStep.ChooseInAgents, decide(claude(pixel), claude(iphone, id = "b")))
    }

    private companion object {
        const val CLAUDE = "claude.ai"
    }
}
