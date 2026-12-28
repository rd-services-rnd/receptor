package app.receptor.broker

import app.receptor.broker.activity.ActivitySettingLines
import app.receptor.broker.risk.Risks
import receptor.core.audit.AgentAuditDetail
import receptor.core.audit.RiskAuditDetail
import receptor.core.policy.AgentMode
import receptor.core.policy.ModeText
import receptor.core.policy.ModeView
import receptor.core.policy.RiskyAbilityId
import kotlin.test.Test
import kotlin.test.assertEquals

class ActivitySettingLinesTest {
    private fun text(id: Int, args: List<Any>): String = StringsXml.getText(id).format(*args.toTypedArray())

    @Test fun anAbilityForOneAgentReadsAsAPastAct() {
        val detail = AgentAuditDetail("Claude", "Location").toStored()
        assertEquals("Turned on Location for Claude", ActivitySettingLines.toAbilityLine(isOn = true, detail, ::text))
        assertEquals("Turned off Location for Claude", ActivitySettingLines.toAbilityLine(isOn = false, detail, ::text))
    }

    @Test fun aPhoneWideAbilityReadsAsAPastAct() {
        assertEquals("Turned on Notifications", ActivitySettingLines.toAbilityLine(isOn = true, "Notifications", ::text))
        assertEquals("Turned off Notifications", ActivitySettingLines.toAbilityLine(isOn = false, "Notifications", ::text))
    }

    @Test fun anAgentNameHoldingTheSeparatorKeepsTodaysLine() {
        val detail = AgentAuditDetail("Claude: work", "Location").toStored()
        assertEquals("Claude: work: Location on", ActivitySettingLines.toAbilityLine(isOn = true, detail, ::text))
        assertEquals("Claude: work: Location off", ActivitySettingLines.toAbilityLine(isOn = false, detail, ::text))
    }

    @Test fun aRiskySwitchReadsAsAPastActByItsTitle() {
        val title = Risks.titleOf(RiskyAbilityId.READ_CODES)
        assertEquals("Turned on Read one-time codes", ActivitySettingLines.toRiskLine(isOn = true, title + RiskAuditDetail.KEPT_ON_SUFFIX, Risks::titleOf, ::text))
        assertEquals("Turned off Read one-time codes", ActivitySettingLines.toRiskLine(isOn = false, title, Risks::titleOf, ::text))
        Risks.Switch.entries.forEach { switch ->
            assertEquals("Turned on ${switch.title}", ActivitySettingLines.toRiskLine(isOn = true, switch.title + RiskAuditDetail.KEPT_ON_SUFFIX, Risks::titleOf, ::text))
        }
    }

    @Test fun aRiskySwitchTitleThisBuildDoesNotKnowShowsAsStored() {
        assertEquals("Turned on Old switch", ActivitySettingLines.toRiskLine(isOn = true, "Old switch" + RiskAuditDetail.KEPT_ON_SUFFIX, Risks::titleOf, ::text))
        assertEquals("Turned off Old switch", ActivitySettingLines.toRiskLine(isOn = false, "Old switch", Risks::titleOf, ::text))
    }

    @Test fun aModeChangeNamesTheAgentAndBothModes() {
        val detail = ModeText.toModeSetDetail("Claude", ModeView.Named(AgentMode.CAREFUL), ModeView.Named(AgentMode.READ_ONLY))
        assertEquals("Changed Claude from Careful to Read only", ActivitySettingLines.toModeLine(detail, ::text))
    }

    @Test fun aModeChangeThatDoesNotParseKeepsTheStoredText() {
        val detail = ModeText.toModeSetDetail("Claude: work", ModeView.Named(AgentMode.CAREFUL), ModeView.Named(AgentMode.READ_ONLY))
        assertEquals("Claude: work: Careful to Read only", ActivitySettingLines.toModeLine(detail, ::text))
    }

    @Test fun aModuleLineNamesTheAppByItsLabel() {
        val labels = mapOf("com.example.module" to "Example module")
        val read = { pkg: String -> labels[pkg] ?: pkg }
        assertEquals("Turned on module Example module", ActivitySettingLines.toModuleLine(R.string.feed_module_on, "com.example.module", read, ::text))
        assertEquals("Turned off module Example module", ActivitySettingLines.toModuleLine(R.string.feed_module_off, "com.example.module", read, ::text))
        assertEquals(
            "Turned off module Example module because its signing certificate changed",
            ActivitySettingLines.toModuleLine(R.string.feed_module_blocked, "com.example.module", read, ::text),
        )
    }

    @Test fun aModuleLineFallsBackToThePackageNameWithoutALabel() {
        assertEquals("Turned on module com.gone", ActivitySettingLines.toModuleLine(R.string.feed_module_on, "com.gone", { it }, ::text))
    }

    @Test fun aRemovedAppPinNamesTheAppAndNeverThePin() {
        assertEquals("Removed the saved PIN for Example: Bank", ActivitySettingLines.toRemovedAppPinLine("Example: Bank: PIN deleted", ::text))
    }
}
