package app.receptor.broker.ui.screens

import app.receptor.broker.BrokerSourceTree
import app.receptor.broker.R
import app.receptor.broker.StringsXml
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ConnectionsTextTest {
    private fun sourceOf(path: String) = BrokerSourceTree.get(path).readText()

    @Test
    fun `the empty state doesn't say yet, because it also shows after connections are removed`() {
        assertEquals("Nothing is connected.", StringsXml.getText(R.string.common_nothing_connected))
    }

    @Test
    fun `the Tailscale row, its page and its setup page share one title`() {
        assertEquals("Tailscale", StringsXml.getText(R.string.common_tailscale))
        assertFalse("connections_tailnet" in StringsXml.texts)
        assertFalse("connect_tailscale" in StringsXml.texts)
        listOf("WaysToReach.kt", "Connections.kt").forEach { file ->
            assertEquals(1, Regex("""R\.string\.common_tailscale\b""").findAll(sourceOf(file)).count(), file)
        }
        assertTrue("Page(stringResource(R.string.common_tailscale), onUp, " in sourceOf("ConnectTailscale.kt"))
    }

    @Test
    fun `the Tailscale row says off from the same status its page uses`() {
        assertEquals("Off", StringsXml.getText(R.string.common_off))
        assertFalse("connections_tailscale_off" in StringsXml.texts)
        val rows = sourceOf("WaysToReach.kt")
        assertTrue("if (tailscale == TailscaleStatus.OFF) StatusLine(stringResource(R.string.common_off)" in rows)
        assertFalse("status.tailnetIp == null" in rows)
    }
}
