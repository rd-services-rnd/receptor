package app.receptor.module.sms

import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.ReceptorJson
import receptor.core.modules.ModuleAbility
import receptor.core.modules.ModuleDeclaration
import receptor.core.modules.ModuleInterface.Standard
import kotlin.test.Test
import kotlin.test.assertEquals
import java.io.File

class TextsDeclarationTest {
    @Test fun `the APK declaration offers Texts at the outbound tier`() {
        val declaration = ModuleDeclaration.parseUtf8(File(checkNotNull(System.getProperty("texts.declaration"))).readBytes())
        assertEquals("app.receptor.module.sms.TextsSettingsActivity", declaration.settings.activity)
        assertEquals("app.receptor.module.sms", declaration.id)
        assertEquals(setOf(Standard.TEXTS.version), declaration.interfaces.toSet())
        val protocol = ReceptorJson.parseToJsonElement(File(checkNotNull(System.getProperty("texts.protocol"))).readText())
            .jsonObject.getValue("interfaces").jsonObject
        assertEquals(Standard.TEXTS.descriptor, protocol.getValue(Standard.TEXTS.version.key).jsonObject.getValue("descriptor")
            .jsonPrimitive.content)
        val ability = declaration.abilities.getValue("texts")
        assertEquals(Standard.TEXTS.version, ability.target)
        assertEquals(ModuleAbility.Tier.OUTBOUND, ability.tier)
    }
}
