package app.receptor.module.screen

import kotlinx.serialization.json.jsonObject
import receptor.core.ReceptorJson
import receptor.core.modules.ModuleAbility
import receptor.core.modules.ModuleDeclaration
import receptor.core.modules.ModuleInterface.Standard
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ScreenDeclarationTest {
    @Test fun theApkDeclaresScreenControlOnly() {
        val declaration = ModuleDeclaration.parseUtf8(File(checkNotNull(System.getProperty("screen.declaration"))).readBytes())
        val protocol = ReceptorJson.parseToJsonElement(File(checkNotNull(System.getProperty("screen.protocol"))).readText())
            .jsonObject.getValue("interfaces").jsonObject
        val expected = setOf(Standard.SCREEN.version)
        assertEquals(expected, declaration.interfaces)
        assertEquals(setOf("screen"), declaration.abilities.keys)
        assertEquals(expected, declaration.abilities.values.map { it.target }.toSet())
        assertTrue(declaration.interfaces.all { it.key in protocol })
        assertTrue(declaration.abilities.values.all { it.tier == ModuleAbility.Tier.ACT })
    }
}
