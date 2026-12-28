package receptor.core.modules

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import receptor.core.sha256Hex
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ModuleChangeTest {
    private val example = ModuleExample.fields
    private val screen = (example.getValue("abilities") as JsonArray).single().jsonObject
    private val approved = ModuleDeclaration.parse(ModuleExample.json)

    @Test fun formatOrderAndUnknownFieldsHaveTheSameStableHash() {
        val reversed = JsonObject(example.entries.reversed().associate { it.toPair() })
        val extendedAbility = JsonObject(screen + ("future" to JsonPrimitive(false)))
        val extended = JsonObject(reversed + mapOf("abilities" to JsonArray(listOf(extendedAbility)), "future" to JsonPrimitive(1)))
        assertEquals("af9c466742b9be9ba2385aded566d1b11fefb662f0ca9cfb4c9a6687cdbc96a1", approved.hash)
        assertEquals(approved.hash, ModuleDeclaration.parse(extended.toString()).hash)

        val second = JsonObject(screen + ("id" to JsonPrimitive("second")))
        val original = declaration(listOf("screen/1", "texts/1"), listOf(screen, second))
        val reordered = declaration(listOf("texts/1", "screen/1"), listOf(second, screen))
        assertEquals(original.hash, reordered.hash)
    }

    @Test fun requirementsFollowInterfacesInTheHashAndAreLeftOutWhenEmpty() {
        assertEquals("af9c466742b9be9ba2385aded566d1b11fefb662f0ca9cfb4c9a6687cdbc96a1", declaration(requires = emptyList()).hash)
        val needy = declaration(requires = listOf("texts/1", "code/1"))
        assertEquals(
            sha256Hex(
                """{"version":1,"id":"example.screen","interfaces":["screen/1"],"requires":["code/1","texts/1"],"abilities":[""" +
                    """{"id":"screen","title":"Screen","description":"Read the current app and act on its screen.",""" +
                    """"interface":"screen/1","tier":"act"}]}""",
            ),
            needy.hash,
        )
        assertEquals(needy.hash, declaration(requires = listOf("code/1", "texts/1")).hash)
        assertNotEquals(approved, needy)
    }

    @Test fun anAddedRequirementNeedsApprovalAndARemovedOneDoesNot() {
        val needy = declaration(requires = listOf("texts/1"))
        val added = ModuleChange.compare(approved, needy)
        assertTrue(added.needsApproval)
        assertEquals(setOf(ModuleInterface.Standard.TEXTS.version), added.newRequirements)

        val removed = ModuleChange.compare(needy, approved)
        assertFalse(removed.needsApproval)
        assertEquals(emptySet(), removed.newRequirements)

        val replaced = ModuleChange.compare(needy, declaration(requires = listOf("code/1")))
        assertEquals(setOf(ModuleInterface.Standard.CODE.version), replaced.newRequirements)
    }

    @Test fun addedAbilitiesAndInterfaceMajorsNeedApproval() {
        val extra = JsonObject(screen + ("id" to JsonPrimitive("other")))
        val proposed = declaration(listOf("screen/1", "screen/2", "texts/1"), listOf(screen, extra))

        val change = ModuleChange.compare(approved, proposed)
        assertTrue(change.needsApproval)
        assertFalse(change.hasChangedId)
        assertFalse(change.hasChangedSlot)
        assertEquals(setOf(ModuleInterface("screen", 2), ModuleInterface.Standard.TEXTS.version), change.newInterfaces)
        assertEquals(setOf("other"), change.abilitiesNeedingApproval)
        assertNotEquals(approved.hash, proposed.hash)
    }

    @Test fun newAbilitiesAreListedByIdWithTheirOwnerText() {
        val extra = JsonObject(screen + mapOf("id" to JsonPrimitive("other"), "title" to JsonPrimitive("Other title")))
        val proposed = declaration(listOf("screen/1"), listOf(screen, extra))
        val listed = ModuleChange.compare(approved, proposed).listNewAbilities(proposed)
        assertEquals(listOf("other"), listed.map { it.id })
        assertEquals("Other title", listed.single().title)
    }

    @Test fun aHigherTierAndAnAbilityMovedToAnAlreadyApprovedInterfaceNeedApproval() {
        val higher = JsonObject(screen + ("tier" to JsonPrimitive("outbound")))
        assertEquals(setOf("screen"), ModuleChange.compare(approved, declaration(abilities = listOf(higher))).abilitiesNeedingApproval)

        val interfaces = listOf("screen/1", "texts/1")
        val withTexts = declaration(interfaces)
        val moved = JsonObject(screen + ("interface" to JsonPrimitive("texts/1")))
        val change = ModuleChange.compare(withTexts, declaration(interfaces, listOf(moved)))
        assertTrue(change.needsApproval)
        assertEquals(emptySet(), change.newInterfaces)
        assertEquals(setOf("screen"), change.abilitiesNeedingApproval)
    }

    @Test fun removalNarrowingAndCopyEditsDoNotNeedApproval() {
        val updated = JsonObject(screen + mapOf("tier" to JsonPrimitive("read"), "title" to JsonPrimitive("Window")))
        val proposed = declaration(abilities = listOf(updated))
        assertFalse(ModuleChange.compare(approved, proposed).needsApproval)
        assertNotEquals(approved.hash, proposed.hash)

        val withTexts = declaration(listOf("screen/1", "texts/1"))
        val withoutAbility = declaration(abilities = emptyList())
        assertFalse(ModuleChange.compare(withTexts, withoutAbility).needsApproval)
    }

    @Test fun aDifferentModuleOrSlotNeedsFreshApproval() {
        val renamed = ModuleDeclaration.parse(JsonObject(example + ("id" to JsonPrimitive("example.other"))).toString())
        val renamedChange = ModuleChange.compare(approved, renamed)
        assertTrue(renamedChange.hasChangedId)
        assertFalse(renamedChange.hasChangedSlot)
        assertTrue(renamedChange.needsApproval)

        val runtime = declaration(listOf("code/1"), emptyList())
        val slot = ModuleDeclaration.parse(
            JsonObject(example + mapOf(
                "interfaces" to JsonArray(listOf(JsonPrimitive("code/1"))),
                "abilities" to JsonArray(emptyList()),
                "slot" to JsonPrimitive("offline1"),
            )).toString(),
        )
        val slotChange = ModuleChange.compare(runtime, slot)
        assertTrue(slotChange.hasChangedSlot)
        assertFalse(slotChange.hasChangedId)
        assertTrue(slotChange.needsApproval)
        assertNotEquals(runtime.hash, slot.hash)
    }

    private fun declaration(
        interfaces: List<String> = listOf("screen/1"),
        abilities: List<JsonObject> = listOf(screen),
        requires: List<String>? = null,
    ) = ModuleDeclaration.parse(JsonObject(example + mapOfNotNull(
        "interfaces" to JsonArray(interfaces.map(::JsonPrimitive)),
        "abilities" to JsonArray(abilities),
        requires?.let { "requires" to JsonArray(it.map(::JsonPrimitive)) },
    )).toString())

    private fun <K, V> mapOfNotNull(vararg pairs: Pair<K, V>?) = pairs.filterNotNull().toMap()
}
