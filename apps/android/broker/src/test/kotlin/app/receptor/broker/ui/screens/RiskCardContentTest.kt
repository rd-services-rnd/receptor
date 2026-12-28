package app.receptor.broker.ui.screens

import app.receptor.broker.BrokerSourceTree
import app.receptor.broker.R
import app.receptor.broker.StringsXml
import receptor.core.policy.AgentMode
import receptor.core.policy.RiskLevel
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertEquals
import kotlin.test.assertNull
import app.receptor.broker.ui.screens.home.RiskCardAction
import app.receptor.broker.ui.screens.home.RiskCardContent

class RiskCardContentTest {
    @Test fun nothingRiskyAndNoAgentAboveTheBrakeShowsNoCard() {
        assertNull(RiskCardContent.find(emptyList(), listOf(AgentMode.CAREFUL.settings, AgentMode.READ_ONLY.settings), hasRiskyAppListItems = false, hasRiskySwitchOn = false))
    }

    @Test fun anAgentAboveTheBrakeOffersToMoveEveryAgentBack() {
        val card = RiskCardContent.find(emptyList(), listOf(AgentMode.CAREFUL.settings, AgentMode.TRUSTED.settings), hasRiskyAppListItems = false, hasRiskySwitchOn = false)
        assertEquals(listOf(RiskCardAction.BACK_TO_BRAKE), card?.actions)
        assertEquals("Risk level: Standard", card?.title)
        assertEquals(false, card?.isHigh)
    }

    @Test fun aSavedPinOffersAReview() {
        val card = RiskCardContent.find(emptyList(), listOf(AgentMode.CAREFUL.settings), hasRiskyAppListItems = true, hasRiskySwitchOn = false)
        assertEquals(listOf(RiskCardAction.REVIEW_APPS), card?.actions)
    }

    @Test fun everyRiskAboveStandardShowsTheBannerWithItsLevel() {
        RiskLevel.entries.filter { it > RiskLevel.STANDARD }.forEach { level ->
            assertEquals("Risk level: ${level.word}", RiskCardContent.find(listOf("Codes" to level), emptyList(), hasRiskyAppListItems = false, hasRiskySwitchOn = false)?.title)
        }
    }

    @Test fun highRiskOrAboveIsShownAsAWarningBanner() {
        val raised = RiskCardContent.find(listOf("Agents run code" to RiskLevel.RAISED), emptyList(), hasRiskyAppListItems = false, hasRiskySwitchOn = false)
        val high = RiskCardContent.find(listOf("Codes" to RiskLevel.HIGH), emptyList(), hasRiskyAppListItems = false, hasRiskySwitchOn = false)
        assertEquals(false, raised?.isHigh)
        assertEquals(true, high?.isHigh)
        assertEquals("Risk level: High", high?.title)
        assertEquals("Codes", high?.details)
    }

    @Test fun theWideAccessLineSitsBetweenTheStrongestRiskAndTheCount() {
        val reasons = listOf("Codes" to RiskLevel.HIGH, "Passwords" to RiskLevel.HIGH)
        val card = RiskCardContent.find(reasons, emptyList(), hasRiskyAppListItems = false, hasRiskySwitchOn = false, wideAccessLine = "Claude has had Full access since 11 Dec")
        assertEquals("Codes\nClaude has had Full access since 11 Dec\nand 1 more", card?.details)
    }

    @Test fun theRiskBannerUsesTheWarningToneNotTheRefusedOne() {
        val source = BrokerSourceTree.get("RiskCard.kt").readText()
        assertTrue("tone = BannerTone.Ask, icon = Glyphs.warning" in source)
        assertFalse("BannerTone.Danger" in source)
    }

    @Test fun anAgentThatActsWithoutAskingIsNamedWhenNoReasonIsStronger() {
        val card = RiskCardContent.find(emptyList(), listOf(AgentMode.AUTOPILOT.settings), hasRiskyAppListItems = false, hasRiskySwitchOn = false)
        assertEquals("Agents can tap inside apps you allowed without asking.", card?.details)
        assertEquals(listOf(RiskCardAction.BACK_TO_BRAKE), card?.actions)
    }

    @Test fun aRiskyPhoneSwitchThatIsOnOffersAReviewOfRiskyAbilities() {
        val card = RiskCardContent.find(listOf("Fill password fields" to RiskLevel.HIGH), listOf(AgentMode.CAREFUL.settings), hasRiskyAppListItems = false, hasRiskySwitchOn = true)
        assertEquals(listOf(RiskCardAction.REVIEW_RISKY_ABILITIES), card?.actions)
    }

    @Test fun aCardOffersAtMostTwoActionsAndKeepsTheMostUsefulFirst() {
        val card = RiskCardContent.find(listOf("Fill password fields" to RiskLevel.HIGH), listOf(AgentMode.TRUSTED.settings), hasRiskyAppListItems = true, hasRiskySwitchOn = true)
        assertEquals(listOf(RiskCardAction.BACK_TO_BRAKE, RiskCardAction.REVIEW_RISKY_ABILITIES), card?.actions)
    }

    @Test fun theReviewButtonsNameWhatTheyOpen() {
        assertEquals("Review apps", StringsXml.getText(R.string.risk_review_apps))
        assertEquals("Review abilities", StringsXml.getText(R.string.risk_review_abilities))
    }
}
