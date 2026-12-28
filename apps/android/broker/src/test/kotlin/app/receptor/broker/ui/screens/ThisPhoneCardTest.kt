package app.receptor.broker.ui.screens

import app.receptor.broker.abilities.Abilities
import receptor.core.features.Features
import app.receptor.broker.R
import app.receptor.broker.StringsXml
import receptor.core.abilities.AbilityId
import kotlin.test.Test
import kotlin.test.assertEquals
import app.receptor.broker.ui.screens.home.listThisPhoneTitles

class ThisPhoneCardTest {
    private fun titles(vararg ids: AbilityId): List<String> =
        listThisPhoneTitles(ids.map { Abilities.get(it, Features.BASE) }).map(StringsXml::getText)

    @Test fun `the card names the first three abilities by their titles`() {
        assertEquals(listOf("Notifications", "Calls", "Contacts"), titles(*Abilities.listOwnerOrder(Features.BASE).map { it.id }.toTypedArray()))
    }

    @Test fun `the card uses contacts and calendar's short title`() {
        assertEquals(listOf("Contacts", "Photos and files", "Location"), titles(AbilityId.CONTACTS, AbilityId.FILES, AbilityId.LOCATION))
    }

    @Test fun `the card's second line counts the abilities it doesn't name, with no risk level`() {
        assertEquals("and 2 more on", StringsXml.getText(R.string.home_abilities_more).format(2))
    }

    @Test fun `only contacts and calendar has a short title of its own`() {
        assertEquals(listOf(AbilityId.CONTACTS), Abilities.listFor(Features.BASE).filter { it.shortTitle != it.title }.map { it.id })
    }
}
