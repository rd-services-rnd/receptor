package app.receptor.broker.ui.screens

import app.receptor.uikit.R as KitR
import app.receptor.broker.GrantFactsFixtures
import app.receptor.broker.BrokerSourceTree
import app.receptor.broker.abilities.Abilities
import receptor.core.features.Feature
import receptor.core.features.Features
import app.receptor.broker.R
import app.receptor.broker.StringsXml
import receptor.core.abilities.AbilityId
import receptor.core.abilities.AbilityStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import app.receptor.broker.ui.screens.abilities.PhoneAbilityText
import app.receptor.broker.ui.screens.abilities.buildStillListedText

class PhoneAbilityTextTest {
    @Test fun `only the location provider offers history and only messaging uses the chat icon`() {
        val base = Abilities.get(AbilityId.LOCATION, Features.BASE)
        assertEquals("Current location", text(base.line))
        assertEquals("Current and last known location", text(base.reads))
        val installed = Features(setOf(Feature.PLACES))
        val location = Abilities.get(AbilityId.LOCATION, installed)
        assertEquals("Current and past places", text(location.line))
        assertEquals("Current and last known location, plus saved history", text(location.reads))
        assertEquals("see where the phone is now and where it has been", text(location.shares))
        val calls = Abilities.get(AbilityId.MESSAGES, Features.BASE)
        assertEquals("Check, make and end calls", text(calls.line))
        assertEquals(R.drawable.ic_call, calls.icon)
        val messages = Abilities.get(AbilityId.MESSAGES, Features(setOf(Feature.TEXT_MESSAGES)))
        assertEquals("Texts and calls", text(messages.line))
        assertEquals(R.drawable.ic_chat, messages.icon)
    }

    @Test fun aPhoneAbilitySummarisesWhichAgentsCanUseIt() {
        assertEquals(PhoneAbilityText("All 3 agents"), build(AbilityStatus.ON, 3, "Claude", "Gemini", "ChatGPT"))
        assertEquals(PhoneAbilityText("Gemini, ChatGPT"), build(AbilityStatus.ON, 3, "Gemini", "ChatGPT"))
        assertEquals(PhoneAbilityText("Claude"), build(AbilityStatus.ON, 1, "Claude"))
        assertEquals(PhoneAbilityText("No agents"), build(AbilityStatus.ON, 3))
        assertEquals(PhoneAbilityText("No agents"), build(AbilityStatus.ON, 0))
    }

    @Test fun AndroidAccessAndPhoneOffTakePrecedenceOverAgentChoices() {
        assertEquals(PhoneAbilityText("Needs Android access", needsAccess = true), build(AbilityStatus.NEEDS_ACCESS, 1, "Claude"))
        assertEquals(PhoneAbilityText("Off"), build(AbilityStatus.OFF, 1, "Claude"))
        assertEquals(PhoneAbilityText("Checking access"), build(AbilityStatus.CHECKING_ACCESS, 1, "Claude"))
        assertEquals(PhoneAbilityText("Not on this phone"), build(AbilityStatus.NOT_ON_THIS_PHONE, 1, "Claude"))
    }

    @Test fun anAbilityWithAccessStillMissingSaysSoInsteadOfListingItsAgents() {
        assertEquals(PhoneAbilityText("Partly on", needsAccess = true), build(AbilityStatus.PARTLY_ON, 2, "Gemini"))
        assertEquals(PhoneAbilityText("Partly on", needsAccess = true), build(AbilityStatus.PARTLY_ON, 3, "Claude", "Gemini", "ChatGPT"))
    }

    @Test fun thePhoneAndAbilityPagesUseTheAgreedCopy() {
        assertEquals("This phone", text(R.string.common_this_phone))
        assertEquals("Check, make and end calls", text(R.string.abilities_messages_line))
        assertEquals("3 contacts", text(R.string.abilities_people_count_other, 3))
        assertEquals("3 contacts agents may call", text(R.string.abilities_people_scope_other, 3))
        assertEquals("4 allowed · 12 hidden", text(R.string.abilities_apps_counts, 4, 12))
        assertEquals("Android's access", text(R.string.abilities_androids_access))
        assertEquals("Allowed", text(R.string.abilities_allowed))
        assertEquals("Allow", text(R.string.abilities_allow))
        assertEquals("and 2 more on", text(R.string.home_abilities_more, 2))
        assertEquals(Abilities.listFor(Features.BASE).map { it.name }, Abilities.listFor(Features.BASE).map { text(it.title) })
    }

    @Test fun theAppsAndAccessPagesSayEachThingOnce() {
        assertEquals("Not allowed · optional", text(R.string.abilities_not_allowed_optional))
        assertEquals(listOf(R.string.abilities_part_change_contacts, R.string.abilities_part_change_events, R.string.abilities_part_all_files), Abilities.listFor(GrantFactsFixtures.withCode).flatMap { it.parts }.filter { it.isOptional }.map { it.name })
    }

    @Test fun stillListedAccessNamesWhatAndroidStillLists() {
        assertEquals("Android still lists Contacts for Receptor.", buildStillListedText(listOf("Contacts"), ::textOf))
        assertEquals("Android still lists Text messages and Phone for Receptor.", buildStillListedText(listOf("Text messages", "Phone"), ::textOf))
        assertEquals("Android still lists Text messages for Receptor Texts.",
            buildStillListedText(listOf("Text messages"), ::textOf, "Receptor Texts"))
        val contacts = Abilities.get(AbilityId.CONTACTS, Features.BASE)
        assertEquals(listOf(R.string.abilities_part_contacts), Abilities.listHeldParts(contacts, listOf(true, false)).map { it.name })
    }

    @Test fun theShareSheetUsesTheAgreedCopy() {
        assertEquals("Share Location?", text(R.string.abilities_share_title, "Location"))
        assertFalse("abilities_turn_on_ask" in StringsXml.texts)
        assertEquals(
            "Agents you choose can see where the phone is now.",
            text(R.string.abilities_share_line, text(Abilities.get(AbilityId.LOCATION, Features.BASE).shares)),
        )
        assertEquals("You can choose who gets access when you connect an agent.", text(R.string.abilities_share_no_agents))
        assertEquals("Trusted · reads without asking", text(R.string.common_agent_line, "Trusted", text(R.string.abilities_share_reads_without_asking)))
        assertEquals("Ask me first · asks each time", text(R.string.common_agent_line, "Ask me first", text(R.string.abilities_share_asks_each_time)))
        assertEquals("Share", text(R.string.abilities_share_confirm))
        assertEquals("Cancel", text(KitR.string.common_cancel))
    }

    private fun build(status: AbilityStatus, agentCount: Int, vararg enabledNames: String) =
        PhoneAbilityText.build(status, agentCount, enabledNames.toList()) { res, args -> text(res, *args.toTypedArray()) }

    private fun text(id: Int, vararg args: Any) = StringsXml.getText(id).format(*args)

    private fun textOf(id: Int, args: List<Any>) = text(id, *args.toTypedArray())

    @Test fun theAllFilesNoteNamesThePartItIsAbout() {
        assertEquals("All files", StringsXml.getText(R.string.abilities_part_all_files))
        assertEquals(
            "All files covers all shared storage, including other apps' files. Allow it only if an agent needs a file there.",
            StringsXml.getText(R.string.abilities_all_files_note),
        )
    }

    @Test fun theHealthPageHasNoNoteAndPutsTheDetailUnderLearnMoreWithTheRiskySwitchNamed() {
        assertFalse("abilities_health_note" in StringsXml.texts)
        assertEquals(
            "Agents allowed in Health Connect can read its screens and delete single entries. Changing apps' access or deleting all its data needs “Tap on permission screens”.",
            StringsXml.getText(R.string.abilities_health_learn_more).format(app.receptor.broker.risk.Risks.Switch.PERMISSIONS.title),
        )
        val page = BrokerSourceTree.get("AndroidAccessScreen.kt").readText()
        val learnMore = page.substringAfter("LearnMore {")
        assertTrue("R.string.abilities_health_learn_more" in learnMore)
    }
}
