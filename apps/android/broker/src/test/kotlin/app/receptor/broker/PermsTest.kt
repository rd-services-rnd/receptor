package app.receptor.broker

import android.Manifest
import app.receptor.broker.commands.Perms
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.abilities.AbilityId
import receptor.core.items.ReadHarness
import kotlin.test.Test
import kotlin.test.assertEquals

class PermsTest {
    @Test
    fun `each ability says what Android allows and what the owner turned on`() = runBlocking {
        val facts = GrantFactsFixtures.facts(
            health = GrantFactsFixtures.healthMissing,
            permissionsHeld = GrantFactsFixtures.locationPermissions + Manifest.permission.READ_CONTACTS,
        )
        val harness = ReadHarness(0, listOf(Perms({ facts }, { it == AbilityId.LOCATION || it == AbilityId.CONTACTS }, { _, id -> id == AbilityId.LOCATION })))
        harness.run("perms")
        val rows = harness.rows.associateBy { it.getValue("ability").jsonPrimitive.content }
        assertEquals(ReadHarness.listPinnedFields("perms"), rows.getValue("location").keys.toList())
        assertEquals(listOf("location", "Location", "granted", "on", "on"), rows.getValue("location").listTexts())
        assertEquals(listOf("contacts", "Contacts and calendar", "limited", "on", "off"), rows.getValue("contacts").listTexts())
        assertEquals(listOf("camera", "Camera", "denied", "off", "off"), rows.getValue("camera").listTexts())
        assertEquals(false, "health" in rows)
    }

    private fun JsonObject.listTexts() = values.map { it.jsonPrimitive.content }
}
