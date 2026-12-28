package app.receptor.broker.ui.screens

import app.receptor.broker.StringsXml
import app.receptor.broker.ui.screens.connect.AddressWords
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class AddressWordsTest {
    private fun build(ownServerHost: String?) = AddressWords(ownServerHost) { id, args -> StringsXml.getText(id).format(*args.toTypedArray()) }

    private val ownServer = build("relay.example")
    private val receptor = build(null)

    @Test fun `an own server is named by its host wherever a phone is removed or can't connect`() {
        assertEquals("Your own Receptor server", ownServer.name)
        assertEquals("Remove this phone from relay.example?", ownServer.removeTitle)
        assertEquals("Agents reaching it through relay.example lose access until you reconnect them.", ownServer.removeLine)
        assertEquals("Couldn't reach relay.example to remove this phone. Try again.", ownServer.removeFailed)
        assertEquals("Can't connect to relay.example.", ownServer.linkCodeFailed)
    }

    @Test fun `no words for an own server mention Receptor's servers`() {
        val words = listOf(ownServer.name, ownServer.removeTitle, ownServer.removeLine, ownServer.removeFailed, ownServer.toFailureLine("Receptor's servers didn't answer in time"))
        assertFalse(words.any { "Receptor's" in it || "from Receptor" in it || "through Receptor" in it }, words.toString())
    }

    @Test fun `the Receptor address keeps its words and the reason a link failed`() {
        assertEquals("Receptor address", receptor.name)
        assertEquals("Remove this phone from Receptor?", receptor.removeTitle)
        assertEquals("Receptor's servers didn't answer in time", receptor.toFailureLine("Receptor's servers didn't answer in time"))
        assertEquals("Can't reach the Receptor address.", receptor.toFailureLine(null))
    }
}
