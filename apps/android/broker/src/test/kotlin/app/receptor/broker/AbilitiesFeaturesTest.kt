package app.receptor.broker

import android.Manifest
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.abilities.GrantFacts
import app.receptor.broker.abilities.GrantStepText
import app.receptor.broker.phone.TextsAccess
import app.receptor.broker.ui.screens.SetupAbility
import app.receptor.broker.ui.screens.listSharedAbilities
import receptor.core.abilities.AbilityId
import receptor.core.abilities.GrantAction
import receptor.core.abilities.GrantKind
import receptor.core.abilities.GrantStep
import receptor.core.abilities.NextGrant
import receptor.core.abilities.PartGrant
import receptor.core.features.Feature
import receptor.core.features.Features
import kotlin.test.Test
import kotlin.test.assertEquals

class AbilitiesFeaturesTest {
    private val withTexts = Features(setOf(Feature.TEXT_MESSAGES))

    private fun listPermissions(features: Features, id: AbilityId): List<String> =
        Abilities.listFor(features).first { it.id == id }.parts.flatMap { it.permissions }

    @Test
    fun `with text messages the messages ability offers texts and calls`() {
        assertEquals(
            listOf(
                Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS, Manifest.permission.SEND_SMS,
                Manifest.permission.READ_PHONE_STATE, Manifest.permission.CALL_PHONE, Manifest.permission.ANSWER_PHONE_CALLS,
            ),
            listPermissions(withTexts, AbilityId.MESSAGES),
        )
    }

    @Test
    fun `the base app offers only calls under messages`() {
        assertEquals(
            listOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.CALL_PHONE, Manifest.permission.ANSWER_PHONE_CALLS),
            listPermissions(Features.BASE, AbilityId.MESSAGES),
        )
    }

    @Test
    fun `the base app has no screen ability and keeps the others but messages unchanged`() {
        val full = Abilities.listFor(withTexts).filterNot { it.id == AbilityId.MESSAGES || it.id == AbilityId.SCREEN }
        val base = Abilities.listFor(Features.BASE).filterNot { it.id == AbilityId.MESSAGES }
        assertEquals(full, base)
    }

    @Test
    fun `SMS grants are planned and measured on the Texts provider`() {
        val brokerFacts = GrantFactsFixtures.facts(permissionsHeld = GrantFactsFixtures.phonePermissions +
            setOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS, Manifest.permission.SEND_SMS))
        val facts = brokerFacts.copy(features = withTexts, texts = GrantFacts.TextsFacts(setOf(Manifest.permission.SEND_SMS)))
        val messages = Abilities.get(AbilityId.MESSAGES, facts.features)
        assertEquals("Messages", StringsXml.getText(messages.title))
        assertEquals(listOf(PartGrant.MISSING, PartGrant.GRANTED, PartGrant.GRANTED), Abilities.toGrants(facts, messages))
        val step = (Abilities.findNextGrant(facts, AbilityId.MESSAGES) as NextGrant.Ask).step
        assertEquals(GrantStep(GrantKind.TEXTS_PERMISSIONS, TextsAccess.READ_PERMISSIONS), step)
        assertEquals(GrantAction.OpenTextsPermissions, GrantAction.build(step.kind, step.permissions, facts.texts.permissionsHeld, emptySet()))
        assertEquals("Open", StringsXml.getText(GrantStepText.toText(step, false).button))
        assertEquals("Calls", StringsXml.getText(Abilities.get(AbilityId.MESSAGES, brokerFacts.features).title))
    }

    @Test
    fun `an ability named in a record is found under the name in force`() {
        assertEquals("Messages", Abilities.find("messages", withTexts)?.name)
        assertEquals("Calls", Abilities.find("messages", Features.BASE)?.name)
        assertEquals(null, Abilities.find("screen", Features.BASE))
        assertEquals(null, Abilities.find("boundary", withTexts))
    }

    @Test
    fun `setup and the shared lists name messages while the texts feature is in force`() {
        fun titles(features: Features) = listSharedAbilities(features, setOf(AbilityId.MESSAGES)).map { StringsXml.getText(it.title) }
        assertEquals(listOf("Messages"), titles(withTexts))
        assertEquals(listOf("Calls"), titles(Features.BASE))
        val shown = SetupAbility.listShown(withTexts, showsMore = true).first { it.id == AbilityId.MESSAGES }
        assertEquals("Messages", StringsXml.getText(shown.title))
    }
}
