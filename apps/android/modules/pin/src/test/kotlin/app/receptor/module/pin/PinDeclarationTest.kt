package app.receptor.module.pin

import receptor.core.modules.ModuleDeclaration
import receptor.core.modules.ModuleInterface.Standard
import receptor.core.policy.RiskyAbilityId
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class PinDeclarationTest {
    @Test fun onlyTheExistingLockScreenSwitchIsDeclared() {
        val bytes = File(checkNotNull(System.getProperty("pin.declaration"))).readBytes()
        val declaration = ModuleDeclaration.parseUtf8(bytes)
        assertEquals("app.receptor.module.pin.PinSettingsActivity", declaration.settings.activity)
        val item = declaration.settings.switches.single()
        assertEquals(Standard.SCREEN_PIN.version, item.label.target)
        assertEquals(RiskyAbilityId.UNLOCK_PIN, item.ability)
        assertEquals(setOf(Standard.SCREEN.version), declaration.requires)
    }
}
