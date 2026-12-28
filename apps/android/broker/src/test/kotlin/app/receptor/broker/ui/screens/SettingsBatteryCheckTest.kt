package app.receptor.broker.ui.screens

import app.receptor.broker.StringsXml
import app.receptor.broker.ui.screens.settings.buildBatteryCheck
import app.receptor.uikit.page.Tone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SettingsBatteryCheckTest {
    private var fixes = 0

    private fun check(isUnrestricted: Boolean) = buildBatteryCheck(isUnrestricted, { StringsXml.getText(it) }) { fixes++ }

    @Test fun `an unrestricted battery reads green with nothing to fix`() {
        val check = check(isUnrestricted = true)
        assertEquals("Battery: unrestricted" to Tone.Ok, check.text to check.tone)
        assertNull(check.fix)
        assertNull(check.onFix)
    }

    @Test fun `an optimised battery reads amber and offers the fix`() {
        val check = check(isUnrestricted = false)
        assertEquals("Battery: Receptor is optimised" to Tone.Ask, check.text to check.tone)
        assertEquals("Fix", check.fix)
        check.onFix?.invoke()
        assertEquals(1, fixes)
    }
}
