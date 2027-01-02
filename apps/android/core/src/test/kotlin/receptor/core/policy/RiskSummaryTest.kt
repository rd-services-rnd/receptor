package receptor.core.policy

import receptor.core.cli.Outbound
import receptor.core.modules.pin.PinReply
import receptor.core.modules.pin.PinTarget
import receptor.core.modules.pin.SavedPinList
import receptor.core.prefs.StoredSwitch
import kotlin.test.Test
import kotlin.test.assertEquals

class RiskSummaryTest {
    private fun reasons(
        agents: List<RiskSummary.Agent> = emptyList(),
        switchedOn: List<RiskyAbilityId> = emptyList(),
        pins: SavedPinList = SavedPinList.NoProvider,
    ) = RiskSummary.listReasons(switchedOn, { it.key }, pins, { "label of $it" }, agents)

    private fun agent(mode: AgentMode, name: String = "Claude") = RiskSummary.Agent(name, mode.settings)

    @Test fun aRetiredCameraSwitchCannotRaiseThePhoneRisk() {
        val stored = mapOf("camera" to StoredSwitch.ON)
        val switches = RiskyAbilityId.entries.associateWith { stored[it.key] ?: StoredSwitch.ABSENT }
        assertEquals(RiskLevel.STANDARD, RiskSummary.level(reasons(switchedOn = RiskSummary.listSwitchedOn(switches))))
    }

    @Test fun eachModeHasItsLevelWithNoPhoneSwitchOn() {
        assertEquals(
            listOf(RiskLevel.STANDARD, RiskLevel.STANDARD, RiskLevel.STANDARD, RiskLevel.RAISED, RiskLevel.HIGH, RiskLevel.HIGH),
            AgentMode.entries.map { RiskSummary.level(reasons(listOf(agent(it)))) },
        )
    }

    @Test fun eachReasonNamesTheAgent() {
        assertEquals(
            listOf("Claude runs code" to RiskLevel.RAISED),
            reasons(listOf(agent(AgentMode.TRUSTED))),
        )
        assertEquals(
            listOf("Claude sends without asking, even after reading content from others" to RiskLevel.HIGH),
            reasons(listOf(agent(AgentMode.AUTOPILOT))),
        )
        assertEquals(
            listOf("Claude sends without asking, even after reading content from others" to RiskLevel.HIGH),
            reasons(listOf(agent(AgentMode.FULL_ACCESS))),
        )
        assertEquals(
            listOf("passwords" to RiskLevel.HIGH, "Claude uses risky abilities" to RiskLevel.HIGH),
            reasons(listOf(agent(AgentMode.FULL_ACCESS)), switchedOn = listOf(RiskyAbilityId.PASSWORDS)),
        )
        val anyAppOnly = AgentMode.CAREFUL.settings.copy(canUseAnyApp = true)
        assertEquals(
            listOf("Claude uses any app you haven't hidden" to RiskLevel.RAISED),
            reasons(listOf(RiskSummary.Agent("Claude", anyAppOnly))),
        )
        val unaskedTextsOnly = AgentMode.CAREFUL.settings.copy(asking = Outbound.entries.toSet() - Outbound.TEXTS)
        assertEquals(
            listOf("Claude sends texts without asking" to RiskLevel.RAISED),
            reasons(listOf(RiskSummary.Agent("Claude", unaskedTextsOnly))),
        )
    }

    @Test fun eachAgentCountsOnceByItsStrongestReason() {
        val twoTrusted = reasons(listOf(agent(AgentMode.TRUSTED, "alpha"), agent(AgentMode.TRUSTED, "beta")))
        assertEquals(
            listOf("alpha runs code" to RiskLevel.RAISED, "beta runs code" to RiskLevel.RAISED),
            twoTrusted,
        )
        assertEquals(RiskSummary.Strongest("alpha runs code", 1), RiskSummary.findStrongest(twoTrusted))
    }

    @Test fun anAgentThatUsesRiskyAbilitiesTakesTheLevelOfTheStrongestSwitchOn() {
        val full = listOf(agent(AgentMode.FULL_ACCESS, "Gemini"))
        assertEquals(RiskLevel.HIGH, RiskSummary.level(reasons(full)))
        val switchedOn = listOf(RiskyAbilityId.SETTINGS, RiskyAbilityId.PASSWORDS)
        assertEquals(listOf("settings" to RiskLevel.SEVERE, "Gemini uses risky abilities" to RiskLevel.SEVERE), reasons(full, switchedOn).take(2))
        assertEquals(RiskLevel.SEVERE, RiskSummary.level(reasons(listOf(agent(AgentMode.CAREFUL)), switchedOn)))
        assertEquals(false, reasons(listOf(agent(AgentMode.AUTOPILOT)), switchedOn).any { "risky" in it.first })
    }

    @Test fun aCustomAgentTakesTheLevelOfTheStrongestAbilityThatBothItAndThePhoneHaveOn() {
        val claude = listOf(RiskSummary.Agent("Claude", AgentMode.CAREFUL.settings.copy(riskyAbilities = setOf(RiskyAbilityId.READ_CODES, RiskyAbilityId.SETTINGS))))
        assertEquals(
            listOf("self_approve" to RiskLevel.HIGHEST, "read_codes" to RiskLevel.HIGH, "Claude uses risky abilities" to RiskLevel.HIGH),
            reasons(claude, listOf(RiskyAbilityId.READ_CODES, RiskyAbilityId.SELF_APPROVE)),
        )
        assertEquals(listOf("self_approve" to RiskLevel.HIGHEST), reasons(claude, listOf(RiskyAbilityId.SELF_APPROVE)))
        assertEquals(emptyList(), reasons(claude))
    }

    @Test fun neverAskingAfterReadingCountsOnlyWhenSomeSendIsUnasked() {
        val asksEverything = AgentMode.CAREFUL.settings.copy(asksAfterReading = false)
        assertEquals(emptyList(), reasons(listOf(RiskSummary.Agent("Claude", asksEverything))))
        assertEquals(emptyList(), reasons(listOf(RiskSummary.Agent("Claude", AgentMode.ASK_ME_FIRST.settings.copy(asking = emptySet(), asksAfterReading = false)))))
    }

    @Test fun phoneSwitchesAndSavedPinsCountWithNoAgent() {
        assertEquals(
            listOf("PIN saved for label of example.bank" to RiskLevel.SEVERE, "pass_codes" to RiskLevel.HIGH),
            reasons(switchedOn = listOf(RiskyAbilityId.PASS_CODES), pins = SavedPinList.Listed(listOf(PinReply.Listed.Entry("example.bank", true)))),
        )
    }

    @Test fun everyRiskyAbilityStoredOnGivesItsReasonAndAnUnreadableValueIsOff() {
        val stored = mapOf(
            RiskyAbilityId.READ_CODES to StoredSwitch.OTHER,
            RiskyAbilityId.PASSWORDS to StoredSwitch.ON,
            RiskyAbilityId.SETTINGS to StoredSwitch.OFF,
            RiskyAbilityId.FULL_ACCESS to StoredSwitch.ON,
        )
        assertEquals(
            listOf("full_access" to RiskLevel.HIGHEST, "passwords" to RiskLevel.HIGH),
            reasons(switchedOn = RiskSummary.listSwitchedOn(stored)),
        )
    }

    @Test fun nothingIsStrongestWhenNothingRaisesTheLevel() {
        assertEquals(null, RiskSummary.findStrongest(emptyList()))
    }

    @Test fun theHighestLevelIsStrongestAndTheRestAreCounted() {
        val reasons = listOf("Claude runs code" to RiskLevel.RAISED, "Settings" to RiskLevel.SEVERE, "Passwords" to RiskLevel.HIGH)
        assertEquals(RiskSummary.Strongest("Settings", 2), RiskSummary.findStrongest(reasons))
    }

    @Test fun onATieTheFirstListedIsStrongest() {
        val reasons = listOf("Read codes" to RiskLevel.HIGH, "Pass codes" to RiskLevel.HIGH, "Passwords" to RiskLevel.HIGH)
        assertEquals(RiskSummary.Strongest("Read codes", 2), RiskSummary.findStrongest(reasons))
    }

    @Test fun everySavedAppPinIsASevereReasonAndTheLockScreenPinIsNot() {
        val pins = SavedPinList.Listed(listOf(
            PinReply.Listed.Entry("example.bank", true),
            PinReply.Listed.Entry(PinTarget.LOCK_SCREEN, false),
            PinReply.Listed.Entry("example.broker", false),
        ))
        assertEquals(
            listOf("PIN saved for label of example.bank" to RiskLevel.SEVERE, "PIN saved for label of example.broker" to RiskLevel.SEVERE),
            reasons(pins = pins),
        )
        assertEquals(RiskLevel.SEVERE, RiskSummary.level(reasons(pins = pins)))
    }

    @Test fun noProviderAddsNoReasonButAnUnreadableListDoes() {
        assertEquals(emptyList(), reasons(pins = SavedPinList.NoProvider))
        assertEquals(emptyList(), reasons(pins = SavedPinList.Listed(emptyList())))
        assertEquals(listOf(RiskSummary.SAVED_PINS_UNREADABLE to RiskLevel.SEVERE), reasons(pins = SavedPinList.Failed))
    }
}
