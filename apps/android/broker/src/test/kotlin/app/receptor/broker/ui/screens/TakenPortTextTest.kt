package app.receptor.broker.ui.screens

import app.receptor.broker.StringsXml
import app.receptor.uikit.page.Tone
import app.receptor.broker.ui.screens.connect.buildListeningChecks
import app.receptor.broker.ui.screens.connect.buildTakenPortCards
import receptor.core.connection.ListenPort
import kotlin.test.Test
import kotlin.test.assertEquals

class TakenPortTextTest {
    private var restarts = 0

    private fun text(id: Int, args: List<Any>): String = StringsXml.getText(id).format(*args.toTypedArray())
    private fun cards(vararg ports: ListenPort) = buildTakenPortCards(ports.toSet(), ::text) { restarts++ }
    private fun checks(vararg ports: ListenPort, tailnetIp: String? = null) = buildListeningChecks(ports.toSet(), tailnetIp, ::text) { restarts++ }

    @Test fun `Home names the port another app is using and offers Restart`() {
        val card = cards(ListenPort.THIS_PHONE, ListenPort.TAILNET).single()
        assertEquals("Another app is using port 8977, which Receptor needs.", card.title)
        assertEquals("Close that app and Receptor will use the port again.", card.text)
        card.actions.single().onClick()
        assertEquals(1, restarts)
        assertEquals("Another app is using port 8978, which Receptor needs.", cards(ListenPort.WEB_ADDRESS).single().title)
        assertEquals(emptyList(), cards())
    }

    @Test fun `Diagnostics never says Receptor listens on a port another app has`() {
        for (port in listOf(ListenPort.THIS_PHONE, ListenPort.TAILNET)) {
            val check = checks(port, tailnetIp = "100.64.0.2").single()
            assertEquals("Another app is using port 8977, which Receptor needs.", check.text)
            assertEquals(Tone.Danger, check.tone)
        }
    }

    @Test fun `Diagnostics shows the web address port beside the ports that still work`() {
        assertEquals(
            listOf("Listening on 127.0.0.1 and 100.64.0.2", "Another app is using port 8978, which Receptor needs."),
            checks(ListenPort.WEB_ADDRESS, tailnetIp = "100.64.0.2").map { it.text },
        )
        assertEquals(listOf("Listening on 127.0.0.1 only: Tailscale is off"), checks().map { it.text })
    }
}
