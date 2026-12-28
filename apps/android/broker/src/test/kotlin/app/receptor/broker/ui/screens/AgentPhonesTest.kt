package app.receptor.broker.ui.screens

import app.receptor.broker.approval.ApprovalFlows
import receptor.core.auth.Connection
import receptor.core.auth.ConnectionKind
import receptor.core.auth.SignInPath
import receptor.core.connection.RelayChoice
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import app.receptor.broker.ui.screens.agent.findAgentPhonesUrl

class AgentPhonesTest {
    private val gateway = "https://relay.example"
    private val path = SignInPath.ReceptorAddress
    private val connection = Connection(
        "agent", "client", "Sample", "https://client.example/callback", "grant", 1, 1,
        via = ApprovalFlows.viaOf(gateway, path, emptySet()), path = path,
    )

    @Test fun `the shortcut sends only the owner to the selected relay without agent details`() {
        assertEquals("https://relay.example/devices", findAgentPhonesUrl(connection, true, gateway))
        assertNull(findAgentPhonesUrl(connection, false, gateway))
        assertNull(findAgentPhonesUrl(connection, true, RelayChoice.RECEPTOR_GATEWAY))
        assertNull(findAgentPhonesUrl(connection.copy(kind = ConnectionKind.Key("read", "hash")), true, gateway))
        for (other in listOf(SignInPath.WebAddress, SignInPath.ThisPhone, SignInPath.Tailnet("peer"), SignInPath.Unknown)) {
            assertNull(findAgentPhonesUrl(connection.copy(path = other), true, gateway))
        }
    }
}
