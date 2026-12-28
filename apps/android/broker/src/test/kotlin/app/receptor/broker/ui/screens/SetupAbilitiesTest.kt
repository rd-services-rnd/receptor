package app.receptor.broker.ui.screens

import app.receptor.broker.abilities.Abilities
import receptor.core.features.Features
import app.receptor.broker.StringsXml
import receptor.core.abilities.AbilityId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SetupAbilitiesTest {
    private val everyAbility = AbilityId.entries.toSet()

    @Test fun `the share list shows five abilities until More is opened`() {
        assertEquals(
            listOf("Notifications", "Calls", "Contacts and calendar", "Photos and files", "Location"),
            SetupAbility.listShown(Features.BASE, showsMore = false).map { StringsXml.getText(it.title) },
        )
    }

    @Test fun `More adds health, app usage, sensors and agent notifications at the end of the share list`() {
        assertEquals(
            listOf(
                "Notifications", "Calls", "Contacts and calendar", "Photos and files", "Location",
                "Health", "App usage", "Sensors and devices", "Agent notifications", "Camera", "Playback",
            ),
            SetupAbility.listShown(Features.BASE, showsMore = true).map { StringsXml.getText(it.title) },
        )
    }

    @Test fun `already shared abilities from More stay visible even before expanding More`() {
        assertEquals(
            listOf(
                AbilityId.NOTIFICATIONS, AbilityId.MESSAGES, AbilityId.CONTACTS,
                AbilityId.FILES, AbilityId.LOCATION, AbilityId.HEALTH,
            ),
            SetupAbility.listShown(Features.BASE, showsMore = false, shared = setOf(AbilityId.HEALTH)).map { it.id },
        )
        assertTrue(SetupAbility.hasHidden(showsMore = false, shared = setOf(AbilityId.HEALTH)))
        assertFalse(SetupAbility.hasHidden(showsMore = false, shared = setOf(AbilityId.HEALTH, AbilityId.USAGE, AbilityId.SENSORS, AbilityId.AGENT_NOTIFICATIONS, AbilityId.CAMERA, AbilityId.PLAYBACK)))
        assertFalse(SetupAbility.hasHidden(showsMore = true, shared = emptySet()))
    }

    @Test fun `the share list follows the owner order`() {
        assertEquals(Abilities.listOwnerOrder(Features.BASE), SetupAbility.listShown(Features.BASE, showsMore = true))
    }

    @Test fun `shared abilities are listed in the owner order`() {
        assertEquals(
            listOf(AbilityId.NOTIFICATIONS, AbilityId.CONTACTS, AbilityId.LOCATION),
            listSharedAbilities(Features.BASE, setOf(AbilityId.LOCATION, AbilityId.SCREEN, AbilityId.CONTACTS, AbilityId.NOTIFICATIONS)).map { it.id },
        )
        assertEquals(Abilities.listOwnerOrder(Features.BASE), listSharedAbilities(Features.BASE, everyAbility))
    }

    @Test fun `every ability has a setup line`() {
        assertEquals(everyAbility, AbilityId.entries.map { SetupAbility.get(it).id }.toSet())
    }
}
