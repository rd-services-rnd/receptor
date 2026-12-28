package app.receptor.broker.ui.screens

import app.receptor.broker.abilities.Abilities
import app.receptor.broker.abilities.GrantFacts
import app.receptor.broker.GrantFactsFixtures
import app.receptor.broker.R
import app.receptor.broker.StringsXml
import androidx.compose.runtime.saveable.SaverScope
import receptor.core.abilities.AbilityId
import receptor.core.abilities.AbilityStatus
import receptor.core.abilities.GrantKind
import receptor.core.features.Feature
import receptor.core.features.Features
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SetupFlowTest {
    @Test
    fun `the first screen links both documents before the owner continues`() {
        val agreement = StringsXml.getText(R.string.setup_consent_agreement)
        assertEquals(
            """By continuing you agree to the <a href="https://receptor.sh/terms">Terms</a> and <a href="https://receptor.sh/privacy">Privacy Policy</a>.""",
            agreement,
        )
    }

    @Test
    fun `setup prepares the phone before connecting an agent`() {
        fun listPath(hasPendingAccess: Boolean) =
            generateSequence(SetupFlow.PHONE) { it.takeUnless { stage -> stage == SetupFlow.CONNECT }?.next(hasPendingAccess) }.toList()
        assertEquals(listOf(SetupFlow.PHONE, SetupFlow.SHARE, SetupFlow.CONNECT), listPath(hasPendingAccess = false))
        assertEquals(listOf(SetupFlow.PHONE, SetupFlow.SHARE, SetupFlow.ACCESS, SetupFlow.CONNECT), listPath(hasPendingAccess = true))
        assertEquals(SetupFlow.SHARE, SetupFlow.CONNECT.previous())
        assertEquals(SetupFlow.SHARE, SetupFlow.ACCESS.previous())
        assertEquals(SetupFlow.PHONE, SetupFlow.SHARE.previous())
    }

    @Test
    fun `a saved step comes back, and one this build doesn't have starts at the phone`() {
        val scope = SaverScope { true }
        SetupFlow.entries.forEach { step ->
            assertEquals(step, SetupFlow.saver.restore(requireNotNull(with(SetupFlow.saver) { scope.save(step) })))
        }
        assertEquals(SetupFlow.PHONE, SetupFlow.saver.restore("WELCOME"))
    }

    @Test
    fun `setup has no allowed sites step`() {
        assertEquals(listOf("PHONE", "SHARE", "ACCESS", "CONNECT"), SetupFlow.entries.map { it.name })
        listOf("setup_sites_lead", "sites_add_another", "sites_added_heading").forEach { assertTrue(it !in StringsXml.texts, it) }
    }

    @Test
    fun `skipping readiness records only incomplete checks`() {
        val incomplete = setOf("fullscreen", "battery", "tile")
        assertEquals(setOf("battery", "tile"), SetupFlow.toSkip(incomplete, setOf("fullscreen")))
        assertTrue(SetupFlow.toSkip(incomplete, incomplete).isEmpty())
    }

    @Test
    fun `select all takes every ability of this app that is available and not shared yet`() {
        val everyId = AbilityId.entries.toSet()
        val base = Abilities.listFor(Features.BASE)
        assertEquals(everyId - AbilityId.SCREEN, SetupFlow.listSelectable(base, shared = emptySet(), available = everyId))
        assertEquals(
            setOf(AbilityId.CONTACTS),
            SetupFlow.listSelectable(base, shared = setOf(AbilityId.FILES), available = setOf(AbilityId.FILES, AbilityId.CONTACTS)),
        )
    }

    @Test
    fun `select all keeps the Health notice before choosing records`() {
        val facts = GrantFactsFixtures.facts(features = Features.BASE)
        val available = Abilities.listAvailable(facts)
        val selected = SetupFlow.listSelectable(Abilities.listFor(facts), emptySet(), available)
        val chosen = SetupFlow.toEnable(selected, emptySet(), available)
        val health = Abilities.planGrants(facts, chosen).single { it.kind == GrantKind.HEALTH_CONNECT }
        assertEquals(listOf(R.string.disclosure_health), disclosureLines(health, chosen))
    }

    @Test
    fun `select all leaves what an add-on brings for the owner to choose`() {
        val everyId = AbilityId.entries.toSet()
        val withEverything = Abilities.listFor(Features(Feature.entries.toSet()))
        assertEquals(everyId - AbilityId.SCREEN - AbilityId.MESSAGES, SetupFlow.listSelectable(withEverything, emptySet(), everyId))
    }

    @Test
    fun `recommended adds notifications and contacts without replacing other choices`() {
        val before = setOf(AbilityId.SCREEN)
        val recommended = SetupFlow.selectRecommended(before, isSelected = false)
        assertEquals(before + setOf(AbilityId.NOTIFICATIONS, AbilityId.CONTACTS), recommended)
        assertEquals(before, SetupFlow.selectRecommended(recommended, isSelected = true))
    }

    @Test
    fun `turn on counts only selected available abilities that are still off`() {
        val selected = setOf(AbilityId.HEALTH, AbilityId.CONTACTS, AbilityId.NOTIFICATIONS, AbilityId.SCREEN)
        val shared = setOf(AbilityId.NOTIFICATIONS)
        val available = AbilityId.entries.toSet() - AbilityId.HEALTH
        val toEnable = SetupFlow.toEnable(selected, shared, available)
        assertEquals(setOf(AbilityId.SCREEN, AbilityId.CONTACTS), toEnable)
        assertEquals(2, toEnable.size)
        assertTrue(SetupFlow.toEnable(emptySet(), shared, available).isEmpty())
    }

    @Test
    fun `setup resources use the wireframe copy and drop removed SetupAccess strings`() {
        val copy = mapOf(
            R.string.setup_welcome_phone to "Choose what this phone shares",
            R.string.setup_welcome_agent to "Pick a mode and narrow its abilities",
            R.string.setup_welcome_activity to "See what Receptor did, and pause in one tap",
            R.string.setup_phone_ready to "Get this phone ready",
            R.string.setup_connection_service to "Receptor Code",
            R.string.setup_share_title to "Share on this phone",
            R.string.setup_share_screen to "Read the screen and use apps",
            R.string.setup_more_abilities_line to "Health, App usage, Sensors",
            R.string.setup_connected_example to "What notifications do I have?",
            R.string.setup_abilities_on to "%1\$d on",
            R.string.abilities_step_open_page to "Open %1\$s and tap %2\$s. If Android says \"Restricted setting\", tap OK.",
            R.string.abilities_restricted_setting to "In App info, tap ⋮, then Allow restricted settings.",
            R.string.abilities_step_go_back to "Go back to %1\$s and turn %2\$s on.",
        )
        copy.forEach { (id, text) -> assertEquals(text, StringsXml.getText(id), StringsXml.getNameOf(id)) }
        assertEquals("Turn on 2 abilities", StringsXml.getText(R.string.setup_turn_on_abilities_other).format(2))
        assertTrue("setup_access_title" !in StringsXml.texts)
        assertTrue("setup_access_line" !in StringsXml.texts)
        assertTrue("setup_restricted_help" !in StringsXml.texts)
        assertTrue("setup_welcome_intro" !in StringsXml.texts)
        assertTrue("setup_share_line" !in StringsXml.texts)
        assertTrue("abilities_files_access_intro" !in StringsXml.texts)
    }

    @Test
    fun `sharing offers turning on abilities while some chosen ones are still off`() {
        val shared = setOf(AbilityId.NOTIFICATIONS)
        assertEquals(SetupFlow.ShareButton.TURN_ON, SetupFlow.toShareButton(toEnable = setOf(AbilityId.CONTACTS), shared = shared))
        assertEquals(SetupFlow.ShareButton.TURN_ON, SetupFlow.toShareButton(toEnable = setOf(AbilityId.CONTACTS), shared = emptySet()))
    }

    @Test
    fun `sharing always has a button that moves on`() {
        assertEquals(SetupFlow.ShareButton.CONTINUE, SetupFlow.toShareButton(toEnable = emptySet(), shared = setOf(AbilityId.NOTIFICATIONS)))
        assertEquals(SetupFlow.ShareButton.CONTINUE_WITHOUT_SHARING, SetupFlow.toShareButton(toEnable = emptySet(), shared = emptySet()))
    }

    @Test
    fun `setup asks for Android access only while a turned-on ability still needs it`() {
        assertFalse(SetupFlow.hasPendingAccess(emptyList()))
        assertFalse(SetupFlow.hasPendingAccess(listOf(AbilityStatus.ON)))
        assertFalse(SetupFlow.hasPendingAccess(listOf(AbilityStatus.ON, AbilityStatus.NOT_ON_THIS_PHONE)))
        assertTrue(SetupFlow.hasPendingAccess(listOf(AbilityStatus.ON, AbilityStatus.NEEDS_ACCESS)))
        assertTrue(SetupFlow.hasPendingAccess(listOf(AbilityStatus.CHECKING_ACCESS)))
        assertTrue(SetupFlow.hasPendingAccess(listOf(AbilityStatus.PARTLY_ON)))
    }

    @Test
    fun `sharing moves on once Photos and files has photos, videos and music, though All files is still off`() {
        val facts = GrantFactsFixtures.facts(shell = GrantFacts.ShellFacts.Reported(hasMedia = true, hasAudio = true, hasAllFiles = false))
        assertFalse(SetupFlow.hasPendingAccess(Abilities.listChosenStatuses(facts, setOf(AbilityId.FILES))))
    }

    @Test
    fun `while in use finishes Location setup`() {
        val facts = GrantFactsFixtures.facts(permissionsHeld = GrantFactsFixtures.locationPermissions)
        assertFalse(SetupFlow.hasPendingAccess(Abilities.listChosenStatuses(facts, setOf(AbilityId.LOCATION))))
    }

    @Test
    fun `the recommended chip is offered until both recommended abilities are on`() {
        assertTrue(SetupFlow.isRecommendedOffered(shared = emptySet()))
        assertTrue(SetupFlow.isRecommendedOffered(shared = setOf(AbilityId.NOTIFICATIONS)))
        assertFalse(SetupFlow.isRecommendedOffered(shared = SetupFlow.recommended))
        assertFalse(SetupFlow.isRecommendedOffered(shared = SetupFlow.recommended + AbilityId.SCREEN))
    }

    @Test
    fun `the Home banner says finish setting up rather than zero steps left`() {
        val title = { stepsLeft: Int -> SetupFlow.toBannerTitle(stepsLeft, { "Finish setting up" }, { "Finish setting up · $it steps left" }) }
        assertEquals("Finish setting up", title(0))
        assertEquals("Finish setting up · 3 steps left", title(3))
    }

    @Test
    fun `the new setup strings read in plain British English`() {
        assertEquals("Continue without sharing", StringsXml.getText(R.string.setup_continue_without_sharing))
        assertEquals("Hide apps", StringsXml.getText(R.string.apps_hide_count_none))
        assertEquals("Hide 1 app", StringsXml.getText(R.string.apps_hide_count_one).format(1))
        assertEquals("Hide 2 apps", StringsXml.getText(R.string.apps_hide_count_other).format(2))
        assertEquals("Finish setting up", StringsXml.getText(R.string.home_setup_finish))
        assertEquals("Code can send data to allowed sites.", StringsXml.getText(R.string.sites_send_warning))
        assertEquals("Suggested sites", StringsXml.getText(R.string.sites_suggested))
        assertEquals("Allow sites", StringsXml.getText(R.string.sites_allow_count_none))
        assertEquals("Allow 1 site", StringsXml.getText(R.string.sites_allow_count_one).format(1))
        assertEquals("Allow 3 sites", StringsXml.getText(R.string.sites_allow_count_other).format(3))
        assertEquals("Allow 1 site?", StringsXml.getText(R.string.sites_allow_many_ask_one).format(1))
        assertEquals("Allow 3 sites?", StringsXml.getText(R.string.sites_allow_many_ask_other).format(3))
    }

    @Test
    fun `the suggested sites carry one name and one warning`() {
        val texts = StringsXml.texts.values
        listOf("starter site", "Ask me for every site", "what agents read to allowed sites").forEach { phrase ->
            assertTrue(texts.none { phrase.lowercase() in it.lowercase() }, phrase)
        }
        listOf("setup_sites_line", "setup_sites_ask_every", "sites_select_starter", "sites_starter_warning", "approval_sandbox_choose_starter_sites", "sites_add_warning")
            .forEach { assertTrue(it !in StringsXml.texts, it) }
        val warning = StringsXml.getText(R.string.sites_send_warning)
        assertTrue(StringsXml.getText(R.string.sandbox_allowed_sites_note).startsWith(warning))
    }
}
