package app.receptor.broker.ui.screens

import app.receptor.broker.StringsXml
import app.receptor.uikit.page.Tone
import app.receptor.broker.ui.screens.settings.findChildProcessCheck
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import receptor.core.doctor.ChildProcessLimit

class ChildProcessCheckTest {
    private fun text(id: Int, args: List<Any>) = StringsXml.getText(id).format(*args.toTypedArray())

    @Test fun `the base alone never needs a child process check`() {
        assertNull(findChildProcessCheck(false, { error("Unexpected settings read") }, ::text) {})
    }

    @Test fun `only a known limit needs attention and a fix`() {
        val limited = requireNotNull(findChildProcessCheck(true, { ChildProcessLimit.LIMITED }, ::text) {})
        assertEquals("Android limits agents' programs to 32", limited.text)
        assertEquals(Tone.Ask, limited.tone)
        assertEquals("Fix", limited.fix)
        assertEquals(Tone.Ok, findChildProcessCheck(true, { ChildProcessLimit.OFF }, ::text) {}?.tone)
        assertNull(findChildProcessCheck(true, { ChildProcessLimit.UNKNOWN }, ::text) {})
    }
}
