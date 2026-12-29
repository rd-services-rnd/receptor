package app.receptor.broker.ui.screens

import app.receptor.broker.StringsXml
import app.receptor.broker.abilities.Abilities
import receptor.core.abilities.AbilityId
import receptor.core.features.Features
import kotlin.test.Test
import kotlin.test.assertEquals

class SetupAbilitiesTest {
    @Test fun `shared abilities are listed in the owner order`() {
        assertEquals(
            listOf(AbilityId.NOTIFICATIONS, AbilityId.CONTACTS, AbilityId.LOCATION),
            listSharedAbilities(Features.BASE, setOf(AbilityId.LOCATION, AbilityId.SCREEN, AbilityId.CONTACTS, AbilityId.NOTIFICATIONS)).map { it.id },
        )
        assertEquals(Abilities.listOwnerOrder(Features.BASE), listSharedAbilities(Features.BASE, AbilityId.entries.toSet()))
    }

    @Test fun `every ability is listed with one short line of its own`() {
        val lines = Abilities.listOwnerOrder(Features.BASE).map { StringsXml.getText(it.title) to StringsXml.getText(toSetupLine(it)) }
        assertEquals("Health Connect data", lines.toMap()["Health"])
        assertEquals("Time spent in apps", lines.toMap()["App usage"])
        assertEquals(lines.size, lines.map { it.second }.toSet().size)
        assertEquals(emptyList(), lines.filter { (_, line) -> line.split(' ').size > 12 })
    }
}
