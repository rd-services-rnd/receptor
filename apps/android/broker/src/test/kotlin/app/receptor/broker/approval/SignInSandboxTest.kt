package app.receptor.broker.approval

import app.receptor.broker.BrokerSourceTree
import app.receptor.broker.R
import app.receptor.broker.StringsXml
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class SignInSandboxTest {
    @Test fun theSandboxPageHasOneTitleInItsTopBar() {
        assertEquals("Set up sandbox", StringsXml.getText(R.string.approval_set_up_sandbox))
        assertFalse("approval_sandbox_install_title" in StringsXml.texts)
        assertFalse("approval_sandbox_set_up_title" in StringsXml.texts)
        val page = BrokerSourceTree.get("SignInSandbox.kt").readText()
        assertFalse("ReceptorTheme.type.title" in page)
    }

}
