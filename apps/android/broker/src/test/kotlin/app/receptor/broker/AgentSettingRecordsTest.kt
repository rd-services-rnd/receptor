package app.receptor.broker

import app.receptor.broker.activity.ActivitySettingLines
import app.receptor.broker.agents.AgentSettingRecord
import app.receptor.broker.agents.AgentSettingRecords
import receptor.core.audit.AuditAction
import receptor.core.cli.Outbound
import receptor.core.policy.AgentChange
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentRecord
import receptor.core.policy.InternetAccess
import receptor.core.policy.ModeChoice
import receptor.core.policy.RiskyAbilityId
import kotlin.test.Test
import kotlin.test.assertEquals

class AgentSettingRecordsTest {
    private fun list(before: AgentRecord, change: AgentChange.Single) = AgentSettingRecords.list("Claude", change, change.plan(before))

    private fun list(before: AgentMode, change: AgentChange.Single) = list(AgentRecord.build(before), change)

    private fun lines(before: AgentRecord, change: AgentChange.Single): List<String> = list(before, change).map {
        val getText = { id: Int, args: List<Any> -> StringsXml.getText(id).format(*args.toTypedArray()) }
        when (it.action) {
            AuditAction.ABILITY_ON -> ActivitySettingLines.toAbilityLine(isOn = true, it.detail, getText)
            AuditAction.ABILITY_OFF -> ActivitySettingLines.toAbilityLine(isOn = false, it.detail, getText)
            AuditAction.MODE_SET -> ActivitySettingLines.toModeLine(it.detail, getText)
            else -> error("no line for ${it.action}")
        }
    }

    private fun lines(before: AgentMode, change: AgentChange.Single) = lines(AgentRecord.build(before), change)

    @Test fun eachSwitchReadsAsAPastActForTheAgent() {
        assertEquals(listOf("Turned on making changes for Claude"), lines(AgentMode.READ_ONLY, AgentChange.SetActs(true)))
        assertEquals(listOf("Turned off making changes for Claude"), lines(AgentMode.CAREFUL, AgentChange.SetActs(false)))
        assertEquals(listOf("Turned on running code for Claude"), lines(AgentMode.CAREFUL, AgentChange.SetCode(true)))
        assertEquals(listOf("Turned off running code for Claude"), lines(AgentMode.TRUSTED, AgentChange.SetCode(false)))
        assertEquals(listOf("Turned on Answer its own requests for Claude"), lines(AgentMode.CAREFUL, AgentChange.SetRiskyAbility(RiskyAbilityId.SELF_APPROVE, true)))
        assertEquals(listOf("Turned off Read one-time codes for Claude"), lines(AgentMode.FULL_ACCESS, AgentChange.SetRiskyAbility(RiskyAbilityId.READ_CODES, false)))
        assertEquals(listOf("Turned off using any app you haven't hidden for Claude"), lines(AgentMode.TRUSTED, AgentChange.SetAnyApp(false)))
    }

    @Test fun askingBeforeEverythingAlsoSaysWhenItStoppedCode() {
        assertEquals(listOf("Turned on asking before everything for Claude"), lines(AgentMode.CAREFUL, AgentChange.SetAsksEveryStep(true)))
        assertEquals(listOf("Turned on asking before everything for Claude", "Turned off running code for Claude"), lines(AgentMode.TRUSTED, AgentChange.SetAsksEveryStep(true)))
        assertEquals(listOf("Turned off asking before everything for Claude"), lines(AgentMode.ASK_ME_FIRST, AgentChange.SetAsksEveryStep(false)))
    }

    @Test fun anInternetChangeSaysWhatItReachesAndNamesTheModeOnlyWhenThatChanged() {
        val custom = AgentRecord(ModeChoice.Custom, AgentMode.FULL_ACCESS.settings.copy(canUseAnyApp = false))
        assertEquals(listOf("Changed Claude from Trusted to Custom", "Turned on internet on allowed sites for Claude"), lines(AgentMode.TRUSTED, AgentChange.SetInternet(InternetAccess.ALLOWED_SITES)))
        assertEquals(listOf("Turned on internet on allowed sites for Claude"), lines(custom, AgentChange.SetInternet(InternetAccess.ALLOWED_SITES)))
        assertEquals(listOf("Turned off internet for Claude"), lines(custom, AgentChange.SetInternet(InternetAccess.OFF)))
        assertEquals(listOf("Changed Claude from Autopilot to Custom", "Turned on internet on any site for Claude"), lines(AgentMode.AUTOPILOT, AgentChange.SetInternet(InternetAccess.ANY_SITE)))
    }

    @Test fun theOlderSwitchesKeepTheirRows() {
        assertEquals(listOf(AgentSettingRecord(AuditAction.APP_ALLOW, "Claude: any app you haven't hidden", "approved")), list(AgentMode.CAREFUL, AgentChange.SetAnyApp(true)))
        assertEquals(listOf(AgentSettingRecord(AuditAction.ASKING_OFF, "Claude: texts")), list(AgentMode.CAREFUL, AgentChange.SetAsking(Outbound.TEXTS, false)))
        assertEquals(listOf(AgentSettingRecord(AuditAction.ASKING_ON, "Claude: after reading content from others")), list(AgentMode.AUTOPILOT, AgentChange.SetAsksAfterReading(true)))
    }
}
