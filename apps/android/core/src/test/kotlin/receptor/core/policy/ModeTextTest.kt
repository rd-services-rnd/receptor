package receptor.core.policy

import receptor.core.abilities.AbilityId
import receptor.core.modules.pin.SavedPinList
import receptor.core.features.Feature
import receptor.core.features.Features
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ModeTextTest {
    @Test fun statusReportsOnlyTheAppsThatNeedApproval() {
        val screen = Features(setOf(Feature.SCREEN_CONTROL))
        val trusted = AgentMode.TRUSTED.settings
        assertEquals("sends and changes after reading other people's words (the owner's setting)", ModeText.toAsks(trusted, screen, "the owner"))
        assertEquals("sends and changes after reading other people's words, taps and typing in Notes (the owner's setting)",
            ModeText.toAsks(trusted, screen, "the owner", listOf("Notes")))
        assertEquals("taps and typing in Notes (the owner's setting)",
            ModeText.toAsks(AgentMode.AUTOPILOT.settings, screen, "the owner", listOf("Notes")))
    }

    @Test fun statusOfAnAgentThatAsksEveryStepAndCantMakeChangesSaysBoth() {
        val asks = { settings: AgentSettings -> ModeText.toAsks(settings, Features(setOf(Feature.SCREEN_CONTROL)), "the owner") }
        assertEquals("every step except basic checks", asks(AgentMode.ASK_ME_FIRST.settings))
        assertEquals("nothing, you have read-only access", asks(AgentMode.READ_ONLY.settings))
        assertEquals("every step except basic checks, and you have read-only access", asks(AgentMode.READ_ONLY.settings.copy(asksEveryStep = true)))
    }

    @Test fun aNamedModeIsTitledWithItsNameAndSubtitle() {
        assertEquals(
            listOf("Ask me first", "Read only", "Careful", "Trusted", "Autopilot", "Full access"),
            AgentMode.entries.map { ModeText.toTitle(ModeView.Named(it)) },
        )
        assertEquals(
            listOf(
                "Asks you before every step",
                "Can read shared data, can't make changes",
                "Uses allowed apps and asks before sending",
                "Uses any app you haven't hidden and runs code offline",
                "Acts without asking and runs code on allowed sites",
                "Acts without asking, uses the risky abilities you've turned on and runs code on any site",
            ),
            AgentMode.entries.map { ModeText.toSubtitle(ModeView.Named(it), Features(Feature.entries.toSet())) },
        )
    }

    @Test fun sharingDescribesHowEachModeReads() {
        val readsWithoutAsking = ModeText.SharedUse.READS_WITHOUT_ASKING
        assertEquals(
            mapOf(
                AgentMode.ASK_ME_FIRST to ModeText.SharedUse.ASKS_EACH_TIME,
                AgentMode.READ_ONLY to readsWithoutAsking,
                AgentMode.CAREFUL to readsWithoutAsking,
                AgentMode.TRUSTED to readsWithoutAsking,
                AgentMode.AUTOPILOT to readsWithoutAsking,
                AgentMode.FULL_ACCESS to readsWithoutAsking,
            ),
            AgentMode.entries.associateWith { ModeText.toSharedUse(it.settings, AbilityId.CONTACTS) },
        )
    }

    @Test fun sharingPlaybackSaysWhichModesActWithoutAsking() {
        val actsWithoutAsking = ModeText.SharedUse.ACTS_WITHOUT_ASKING
        assertEquals(
            mapOf(
                AgentMode.ASK_ME_FIRST to ModeText.SharedUse.ASKS_EACH_TIME,
                AgentMode.READ_ONLY to ModeText.SharedUse.READS_WITHOUT_ASKING,
                AgentMode.CAREFUL to actsWithoutAsking,
                AgentMode.TRUSTED to actsWithoutAsking,
                AgentMode.AUTOPILOT to actsWithoutAsking,
                AgentMode.FULL_ACCESS to actsWithoutAsking,
            ),
            AgentMode.entries.associateWith { ModeText.toSharedUse(it.settings, AbilityId.PLAYBACK) },
        )
    }

    @Test fun sharingUsesTheActualSettingsForCustomModes() {
        val settings = AgentMode.TRUSTED.settings
        assertEquals(ModeText.SharedUse.ASKS_EACH_TIME, ModeText.toSharedUse(settings.copy(asksEveryStep = true, code = CodeAccess.NONE), AbilityId.PLAYBACK))
        assertEquals(ModeText.SharedUse.READS_WITHOUT_ASKING, ModeText.toSharedUse(settings.copy(canAct = false), AbilityId.PLAYBACK))
    }

    @Test fun customIsTitledCustomAndSaysItFollowsTheOwnersSettings() {
        assertEquals("Custom", ModeText.toTitle(ModeView.Custom(null)))
        assertEquals("Follows the settings you choose", ModeText.toSubtitle(ModeView.Custom(null), Features.BASE))
    }

    @Test fun customThatEqualsAModeSaysWhichOne() {
        assertEquals(
            AgentMode.entries.map { "Custom, same as ${it.label}" },
            AgentMode.entries.map { ModeText.toTitle(ModeView.Custom(it)) },
        )
    }

    @Test fun aModeChangeNamesTheAgentAndBothModes() {
        assertEquals(
            "Claude: Read only to Full access",
            ModeText.toModeSetDetail("Claude", ModeView.Named(AgentMode.READ_ONLY), ModeView.Named(AgentMode.FULL_ACCESS)),
        )
    }

    @Test fun standardRiskShowsOnlyItsWord() {
        assertEquals("Risk level: Standard", ModeText.toRiskLine(RiskLevel.STANDARD))
    }

    @Test fun aRaisedRiskSaysWhatItMeans() {
        assertEquals("Risk level: Raised. ${RiskLevel.RAISED.meaning}", ModeText.toRiskLine(RiskLevel.RAISED))
    }

    @Test fun theRiskTitleIsTheLevelWord() {
        assertEquals("Risk level: Highest", ModeText.toRiskTitle(RiskLevel.HIGHEST))
    }

    @Test fun theRiskDetailsWhileAnAgentActsSayWhatPressesInsideAllowedAppsDoNotAsk() {
        assertEquals(listOf("Agents can tap inside apps you allowed without asking."), ModeText.listRiskDetails(emptyList(), anyAgentActsWithoutAsking = true))
    }

    @Test fun theRiskDetailsWhileNoAgentActsAreEmpty() {
        assertEquals(emptyList(), ModeText.listRiskDetails(emptyList(), anyAgentActsWithoutAsking = false))
    }

    @Test fun theRiskDetailsNameTheOneThingThatRaisesTheLevel() {
        assertEquals(listOf("Claude runs code"), ModeText.listRiskDetails(listOf("Claude runs code" to RiskLevel.RAISED), anyAgentActsWithoutAsking = true))
    }

    @Test fun theRiskDetailsNameTheStrongestThingAndCountTheRestWhateverTheOrder() {
        val reasons = listOf(
            "Claude sends texts without asking" to RiskLevel.RAISED,
            "Tap in Settings, installers and the Play Store" to RiskLevel.SEVERE,
            "Fill password fields" to RiskLevel.HIGH,
        )
        assertEquals(listOf("Tap in Settings, installers and the Play Store", "and 2 more"), ModeText.listRiskDetails(reasons, anyAgentActsWithoutAsking = true))
    }

    @Test fun theRiskDetailsCountTwoTrustedAgentsOnceEach() {
        val reasons = RiskSummary.listReasons(
            emptyList(),
            { it.key },
            SavedPinList.NoProvider,
            { it },
            listOf(RiskSummary.Agent("alpha", AgentMode.TRUSTED.settings), RiskSummary.Agent("beta", AgentMode.TRUSTED.settings)),
        )
        assertEquals(listOf("alpha runs code", "and 1 more"), ModeText.listRiskDetails(reasons, anyAgentActsWithoutAsking = true))
    }

    @Test fun activitySaysWhatItCantShowWhileAnAgentRunsCode() {
        assertEquals(SHELL_ACTIVITY_LINE, ModeText.findActivityLine(anyAgentRunsCode = true, showsShellRuns = false))
        assertEquals(SHELL_ACTIVITY_LINE, ModeText.findActivityLine(anyAgentRunsCode = true, showsShellRuns = true))
    }

    @Test fun activitySaysWhatItCantShowWhenItListsShellRunsFromBeforeNoAgentRanCode() {
        assertEquals(SHELL_ACTIVITY_LINE, ModeText.findActivityLine(anyAgentRunsCode = false, showsShellRuns = true))
    }

    @Test fun activityHasNoShellLineWhenNoProgramsRan() {
        assertNull(ModeText.findActivityLine(anyAgentRunsCode = false, showsShellRuns = false))
    }
}

private const val SHELL_ACTIVITY_LINE = "Activity doesn't show what agents' own programs do."
