package app.receptor.broker.ui.screens

import app.receptor.broker.BrokerSourceTree
import app.receptor.broker.R
import app.receptor.broker.StringsXml
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AddressProvenanceTest {
    @Test fun `the line under an address asks the owner to check it`() {
        assertEquals("Check this is the address you expect.", StringsXml.getText(R.string.connect_reported_by_shell))
    }

    @Test fun `the one-time link code shows no address line`() {
        val lines = BrokerSourceTree.get("Gateway.kt").readLines()
        val code = lines.single { "answer.code" in it }
        assertTrue("CodeBlock(answer.code)" in code)
        assertTrue(lines.none { "ReportedByShellCode(answer" in it })
    }
}
