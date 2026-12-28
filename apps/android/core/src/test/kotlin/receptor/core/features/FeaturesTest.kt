package receptor.core.features

import receptor.core.policy.AgentMode
import receptor.core.policy.AgentRecord
import receptor.core.policy.CodeAccess
import receptor.core.policy.InternetAccess
import receptor.core.policy.ModeChoice
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class FeaturesTest {
    private val withCode = Features(setOf(Feature.CODE))

    @Test fun theBaseAppHasNoFeatureButNeedsNoneForTheRest() {
        Feature.entries.forEach { assertFalse(Features.BASE.has(it)) }
        assertTrue(Features.BASE.has(null))
    }

    @Test fun theBaseAppOffersOnlyTheModesThatRunNoCode() {
        assertEquals(listOf(AgentMode.ASK_ME_FIRST, AgentMode.READ_ONLY, AgentMode.CAREFUL), Features.BASE.listOffered(AgentMode.entries))
        assertEquals(listOf(AgentMode.READ_ONLY, AgentMode.CAREFUL), Features.BASE.listOffered(AgentMode.SHOWN_FIRST))
    }

    @Test fun theBaseAppKeepsARecordThatRunsNoCode() {
        Features.BASE.listOffered(AgentMode.entries).map(AgentRecord::build).forEach { assertSame(it, Features.BASE.toAllowed(it)) }
    }

    @Test fun theBaseAppTakesCodeInternetAndRiskyAbilitiesAwayFromAStoredCodeMode() {
        listOf(AgentMode.TRUSTED, AgentMode.AUTOPILOT, AgentMode.FULL_ACCESS).forEach { mode ->
            val allowed = Features.BASE.toAllowed(AgentRecord.build(mode))
            assertEquals(ModeChoice.Custom, allowed.choice)
            assertEquals(mode.settings.copy(code = CodeAccess.NONE, internet = InternetAccess.OFF, riskyAbilities = emptySet()), allowed.settings)
        }
    }

    @Test fun theBaseAppNamesTheModeWhenTheNarrowedSettingsMatchOne() {
        val record = AgentRecord(ModeChoice.Custom, AgentMode.CAREFUL.settings.copy(code = CodeAccess.OFFLINE))
        assertEquals(AgentRecord.build(AgentMode.CAREFUL), Features.BASE.toAllowed(record))
    }

    @Test fun codeOffersEveryModeButFullAccess() {
        assertEquals(AgentMode.entries - AgentMode.FULL_ACCESS, withCode.listOffered(AgentMode.entries))
    }

    @Test fun codeKeepsAStoredFullAccessRecordWithoutItsRiskyAbilities() {
        val allowed = withCode.toAllowed(AgentRecord.build(AgentMode.FULL_ACCESS))
        assertEquals(AgentMode.FULL_ACCESS.settings.copy(riskyAbilities = emptySet()), allowed.settings)
    }
}
