package app.receptor.broker.ui.screens.module

import app.receptor.broker.StringsXml
import kotlin.test.Test
import kotlin.test.assertEquals

class ModuleAgentsTextTest {
    @Test fun `an agent's unlock line says whether it has the ability and whether the phone allows it`() {
        assertEquals("Can unlock", StringsXml.getText(toUnlockLabel(isGiven = true, isOnForPhone = true)))
        assertEquals("Off on this phone", StringsXml.getText(toUnlockLabel(isGiven = true, isOnForPhone = false)))
        assertEquals("Off", StringsXml.getText(toUnlockLabel(isGiven = false, isOnForPhone = true)))
        assertEquals("Off", StringsXml.getText(toUnlockLabel(isGiven = false, isOnForPhone = false)))
    }
}
