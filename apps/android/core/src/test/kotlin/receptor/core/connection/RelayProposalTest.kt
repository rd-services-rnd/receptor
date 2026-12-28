package receptor.core.connection

import kotlin.test.*
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.android.BrokerLaunchAction
import receptor.core.protocol.ProtocolRelay
import receptor.core.remote.RelayNarrowTestVector

class RelayProposalTest {
    private val key = RelayNarrowTestVector.PUBLIC_KEY
    private val link = "app.receptor.broker://relay/v1/relay.example/" + key.trimEnd('=').replace('/', '_').replace('+', '-')
    private val document = """{"version":1,"origin":"https://relay.example","publicKey":"$key"}"""

    @Test fun theScannedKeyMustMatchTheDocumentAndTheSavedChoice() {
        val spec = ProtocolRelay.getSection("discovery")
        assertEquals(RelayProposal.PATH, spec.getValue("path").jsonPrimitive.content)
        assertEquals(RelayProposal.VERSION.toString(), spec.getValue("version").jsonPrimitive.content)
        assertEquals(RelayProposal.FIELDS, ProtocolRelay.listTexts(spec.getValue("fields")).toSet())
        val action = assertIs<BrokerLaunchAction.AddRelay>(BrokerLaunchAction.resolve(link, null, null, null, false, false))
        val proposal = assertNotNull(RelayProposal.find(action.link, "") { error(it) })
        assertEquals("f06b 0fb5 0177 9051 709f 860f", proposal.fingerprint)
        assertTrue(proposal.matches(document) { error(it) })
        val saved = RelayChoice.parseStored(proposal.toStored(), "") { error(it) }
        assertEquals("relay.example", saved.controlHost)
        assertEquals(proposal.choice.sequenceKey, saved.sequenceKey)
        for (bad in listOf(document.replace(key, "other"), document.replace("relay.example", "other.example"),
            document.replace(":1,", ":2,"), document.replace(":1,", ":\"1\","), document.replace("{", """{"extra":1,"""))) {
            assertFalse(proposal.matches(bad) { error(it) })
        }
    }

    @Test fun aLinkCannotReplaceTheBundledKeyOrRunFromHistory() {
        assertEquals(BrokerLaunchAction.Unchanged, BrokerLaunchAction.resolve(link, null, null, null, false, true))
        assertEquals(BrokerLaunchAction.Unchanged, BrokerLaunchAction.resolve(link, null, null, null, true, false))
        val events = mutableListOf<String>()
        assertNull(RelayProposal.find(link, key, events::add))
        for (bad in listOf(link + "#x", link + "?x", link.dropLast(1), link.replace("v1", "v2"), link.replace("relay.example", "127.0.0.1"),
            link.replace("relay.example", "mcp.receptor.sh"), link.replace("relay.example", "user@relay.example"), link.replace("relay.example", "relay.example:443"))) {
            assertNull(RelayProposal.find(bad, "", events::add))
        }
    }
}
