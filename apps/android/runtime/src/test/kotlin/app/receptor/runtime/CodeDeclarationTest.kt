package app.receptor.runtime

import kotlinx.serialization.json.jsonObject
import receptor.core.ReceptorJson
import receptor.core.modules.CodeSlotRules
import receptor.core.modules.ModuleAbility
import receptor.core.modules.ModuleDeclaration
import receptor.core.modules.ModuleInterface.Standard
import receptor.core.policy.CodeAccess
import receptor.core.policy.InternetAccess
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CodeDeclarationTest {
    @Test fun theRuntimeDeclaresTheSlotlessCodeModuleOnly() {
        val declaration = ModuleDeclaration.parseUtf8(File(checkNotNull(System.getProperty("code.declaration"))).readBytes())
        assertNull(declaration.settings.activity)
        val protocol = ReceptorJson.parseToJsonElement(File(checkNotNull(System.getProperty("code.protocol"))).readText())
            .jsonObject.getValue("interfaces").jsonObject
        val expected = setOf(Standard.CODE.version)

        assertEquals(CodeSlotRules.OFFICIAL_MODULE_ID, declaration.id)
        assertEquals(expected, declaration.interfaces)
        val grants = declaration.settings.grants.associate { it.label.id to it.choices.map { choice -> choice.id } }
        assertEquals(mapOf(
            CodeAccess.STATUS_KEY to CodeAccess.entries.map { it.key },
            InternetAccess.STATUS_KEY to InternetAccess.entries.map { it.key },
        ), grants)
        assertNull(declaration.slot)
        assertTrue(declaration.requires.isEmpty())
        assertEquals(setOf("code"), declaration.abilities.keys)
        assertEquals(expected, declaration.abilities.values.map { it.target }.toSet())
        assertTrue(declaration.abilities.values.all { it.tier == ModuleAbility.Tier.ACT })
        assertTrue(declaration.interfaces.all { it.key in protocol })
    }
}
