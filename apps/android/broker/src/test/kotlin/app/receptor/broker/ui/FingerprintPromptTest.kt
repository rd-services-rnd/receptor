package app.receptor.broker.ui

import app.receptor.broker.StringsXml
import app.receptor.uikit.R as KitR
import receptor.core.cli.Outbound
import receptor.core.policy.AgentChange
import receptor.core.policy.AgentMode
import receptor.core.policy.InternetAccess
import receptor.core.policy.RiskyAbilityId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FingerprintPromptTest {
    private fun prompt(change: AgentChange) = toFingerprintPrompt("Claude", change) { id, args -> StringsXml.getText(id).format(*args.toTypedArray()) }

    @Test fun aCheckAndroidCannotExplainIsWordedPlainly() {
        assertEquals("Couldn't check your fingerprint.", StringsXml.getText(KitR.string.common_fingerprint_unavailable))
    }

    @Test fun eachPromptForOneAgentNamesThatAgent() {
        assertEquals("Let Claude work in any app you haven't hidden?", prompt(AgentChange.SetAnyApp(true)))
        assertEquals("Stop asking Claude about texts?", prompt(AgentChange.SetAsking(Outbound.TEXTS, false)))
        assertEquals("Stop asking after Claude reads content from others?", prompt(AgentChange.SetAsksAfterReading(false)))
        assertEquals("Move Claude to Trusted?", prompt(AgentChange.UseMode(AgentMode.TRUSTED)))
        assertEquals("Move Claude to Careful?", prompt(AgentChange.NarrowTo(AgentMode.CAREFUL)))
        assertEquals("Let Claude's code reach allowed sites?", prompt(AgentChange.SetInternet(InternetAccess.ALLOWED_SITES)))
        assertEquals("Let Claude make changes?", prompt(AgentChange.SetActs(true)))
        assertEquals("Stop asking before Claude does anything?", prompt(AgentChange.SetAsksEveryStep(false)))
        assertEquals("Let Claude run code?", prompt(AgentChange.SetCode(true)))
        assertEquals("Turn on Answer its own requests for Claude?", prompt(AgentChange.SetRiskyAbility(RiskyAbilityId.SELF_APPROVE, true)))
        assertEquals("Allow internet in Claude's sandbox?", prompt(AgentChange.SetInternet(InternetAccess.ANY_SITE)))
    }

    @Test fun everyStopAskingPromptNamesWhatItStopsAskingAbout() {
        assertEquals(
            listOf(
                "Stop asking Claude about texts?",
                "Stop asking Claude about calls?",
                "Stop asking Claude about answers?",
                "Stop asking Claude about shared files?",
                "Stop asking Claude about trigger events?",
                "Stop asking Claude about changes to contacts and events?",
            ),
            Outbound.entries.map { prompt(AgentChange.SetAsking(it, false)) },
        )
    }

    @Test fun noChangeToOneAgentAsksAboutAgentsInGeneral() {
        val changes = AgentMode.entries.flatMap { listOf(AgentChange.UseMode(it), AgentChange.NarrowTo(it)) } +
            Outbound.entries.map { AgentChange.SetAsking(it, false) } +
            RiskyAbilityId.entries.map { AgentChange.SetRiskyAbility(it, true) } +
            listOf(AgentChange.SetActs(true), AgentChange.SetAsksEveryStep(false), AgentChange.SetCode(true), AgentChange.SetAsksAfterReading(false), AgentChange.SetAnyApp(true), AgentChange.SetInternet(InternetAccess.ALLOWED_SITES), AgentChange.SetInternet(InternetAccess.ANY_SITE))
        changes.forEach { change ->
            val text = prompt(change)
            assertTrue("Claude" in text && "agents" !in text, "$change: $text")
        }
    }
}
