package app.receptor.sandbox

import kotlinx.serialization.json.jsonObject
import receptor.core.ReceptorJson
import receptor.core.modules.CodeSlotRules
import receptor.core.modules.ModuleDeclaration
import receptor.core.modules.ModuleInterface.Standard
import receptor.core.sandbox.SandboxSlot
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SandboxDeclarationTest {
    @Test fun theSandboxDeclaresItsFlavourSlotInTheCodeGroup() {
        val declaration = ModuleDeclaration.parseUtf8(File(checkNotNull(System.getProperty("sandbox.declaration"))).readBytes())
        val protocol = ReceptorJson.parseToJsonElement(File(checkNotNull(System.getProperty("sandbox.protocol"))).readText())
            .jsonObject.getValue("interfaces").jsonObject
        val expectedSlot = assertNotNull(SandboxSlot.findByPackage(BuildConfig.APPLICATION_ID))

        assertEquals(CodeSlotRules.OFFICIAL_MODULE_ID, declaration.id)
        assertEquals(setOf(Standard.CODE.version), declaration.interfaces)
        assertEquals(expectedSlot, declaration.slot)
        assertTrue(declaration.abilities.isEmpty())
        assertTrue(declaration.requires.isEmpty())
        assertTrue(declaration.interfaces.all { it.key in protocol })
    }
}
