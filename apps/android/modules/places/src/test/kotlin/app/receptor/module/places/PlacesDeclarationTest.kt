package app.receptor.module.places

import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.ReceptorJson
import receptor.core.modules.ModuleAbility
import receptor.core.modules.ModuleDeclaration
import receptor.core.modules.ModuleInterface.Standard
import kotlin.test.Test
import kotlin.test.assertEquals
import java.io.File

class PlacesDeclarationTest {
    @Test fun `the APK declaration offers Places at the act tier`() {
        val declaration = ModuleDeclaration.parseUtf8(File(checkNotNull(System.getProperty("places.declaration"))).readBytes())
        assertEquals("app.receptor.module.places.PlacesSettingsActivity", declaration.settings.activity)
        assertEquals("app.receptor.module.places", declaration.id)
        assertEquals(setOf(Standard.PLACES.version), declaration.interfaces.toSet())
        val protocol = ReceptorJson.parseToJsonElement(File(checkNotNull(System.getProperty("places.protocol"))).readText())
            .jsonObject.getValue("interfaces").jsonObject
        assertEquals(Standard.PLACES.descriptor, protocol.getValue(Standard.PLACES.version.key).jsonObject.getValue("descriptor")
            .jsonPrimitive.content)
        val ability = declaration.abilities.getValue("places")
        assertEquals(Standard.PLACES.version, ability.target)
        assertEquals(ModuleAbility.Tier.ACT, ability.tier)
    }
}
