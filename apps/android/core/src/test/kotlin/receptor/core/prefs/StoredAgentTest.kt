package receptor.core.prefs

import receptor.core.cli.Outbound
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentRecord
import receptor.core.policy.AgentSettings
import receptor.core.policy.CodeAccess
import receptor.core.policy.InternetAccess
import receptor.core.policy.ModeChoice
import receptor.core.policy.ModeView
import receptor.core.policy.RiskyAbilityId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StoredAgentTest {
    @Test fun everyModeAndACustomRecordReadBackAsStored() {
        val records = AgentMode.entries.map(AgentRecord::build) +
            AgentRecord(ModeChoice.Custom, AgentSettings(false, true, true, setOf(Outbound.CALLS, Outbound.WEBHOOKS), false, CodeAccess.OFFLINE, InternetAccess.ALLOWED_SITES, setOf(RiskyAbilityId.SELF_APPROVE, RiskyAbilityId.READ_CODES)))
        records.forEach { assertEquals(it, StoredAgent.parse(StoredAgent.toStored(it)) {}) }
    }

    @Test fun theStoredFieldsKeepTheirNames() {
        assertEquals(
            """{"mode":"careful","asksEveryStep":false,"acts":true,"anyApp":false,"asking":["texts","calls","answers","shares","webhooks","changes"],"asksAfterReading":true,"code":"none","internet":"off","riskyAbilities":[]}""",
            StoredAgent.toStored(AgentRecord.build(AgentMode.CAREFUL)),
        )
        val withAbilities = AgentRecord(ModeChoice.Custom, AgentMode.CAREFUL.settings.copy(riskyAbilities = setOf(RiskyAbilityId.SELF_APPROVE, RiskyAbilityId.READ_CODES)))
        assertEquals("""["read_codes","self_approve"]""", StoredAgent.toStored(withAbilities).substringAfter("\"riskyAbilities\":").removeSuffix("}"))
    }

    @Test fun aRowThatStillHasTheMessagingKeyReadsAsItsMode() {
        val failures = mutableListOf<String>()
        val stored = """{"mode":"careful","asksEveryStep":false,"acts":true,"anyApp":false,"asking":["texts","calls","answers","shares","webhooks","changes"],"asksAfterReading":true,"messaging":"always","code":"none","internet":"off","risky":false}"""
        assertEquals(AgentRecord.build(AgentMode.CAREFUL), StoredAgent.parse(stored) { failures += it })
        assertEquals(emptyList(), failures)
    }

    @Test fun anAbsentRecordIsNoAgentAndAnUnreadableOneIsRecorded() {
        val failures = mutableListOf<String>()
        assertNull(StoredAgent.parse(null) { failures += it })
        assertEquals(emptyList(), failures)
        val careful = StoredAgent.toStored(AgentRecord.build(AgentMode.CAREFUL))
        listOf(
            "",
            "{",
            careful.replace("careful", "dont_ask"),
            careful.replace("\"none\"", "\"sometimes\""),
            careful.replace("\"off\"", "\"always\""),
            careful.replace("\"off\"", "\"allowed_sites\""),
            careful.replace("\"calls\"", "\"faxes\""),
        ).forEach {
            assertNull(StoredAgent.parse(it) { failures += it })
        }
        assertEquals(List(7) { "Invalid stored agent" }, failures)
    }

    @Test fun anUnknownRiskyAbilityOrCodeInAnAgentThatAsksEveryStepIsRecordedAsInvalid() {
        val failures = mutableListOf<String>()
        val careful = StoredAgent.toStored(AgentRecord.build(AgentMode.CAREFUL))
        assertNull(StoredAgent.parse(careful.replace("\"riskyAbilities\":[]", "\"riskyAbilities\":[\"camera\",\"teleport\"]")) { failures += it })
        val trusted = StoredAgent.toStored(AgentRecord.build(AgentMode.TRUSTED))
        assertNull(StoredAgent.parse(trusted.replace("\"asksEveryStep\":false", "\"asksEveryStep\":true")) { failures += it })
        assertEquals(List(2) { "Invalid stored agent" }, failures)
    }

    @Test fun aFullAccessRowFromBeforeTheListReadsAsCustomWithEverythingButTheRiskyAbilities() {
        val failures = mutableListOf<String>()
        val stored = """{"mode":"full_access","asksEveryStep":false,"acts":true,"anyApp":true,"asking":[],"asksAfterReading":false,"messaging":"never","code":"online","internet":"any_site","risky":true}"""
        val read = StoredAgent.parse(stored) { failures += it }
        assertEquals(ModeView.Custom(null), read?.view)
        assertEquals(AgentMode.FULL_ACCESS.settings.copy(riskyAbilities = emptySet()), read?.settings)
        assertEquals(emptyList(), failures)
    }
}
