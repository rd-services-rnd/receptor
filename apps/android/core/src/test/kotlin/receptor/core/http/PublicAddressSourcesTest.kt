package receptor.core.http

import receptor.core.connection.HostedKind
import receptor.core.wire.RuntimeHeartbeat
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PublicAddressSourcesTest {
    private val gateway = HostedKind.Gateway("https://mcp.example.test")

    private fun sources(
        kind: HostedKind,
        savedHostedUrl: String = "",
        reportedHostedUrl: String? = null,
        hostedState: String = RuntimeHeartbeat.HOSTED_OFF,
    ) = PublicAddress.Sources(kind, savedHostedUrl, reportedHostedUrl, hostedState)

    @Test fun `a gateway phone's address is the one the Shell reported`() {
        assertEquals(PublicAddress("https://h.example/mcp"), PublicAddress.find(sources(gateway, "https://old.example/mcp", "https://h.example/mcp", RuntimeHeartbeat.HOSTED_ASLEEP)))
    }

    @Test fun `a gateway phone falls back to the address saved before the Shell reported`() {
        assertEquals(PublicAddress("https://old.example/mcp"), PublicAddress.find(sources(gateway, savedHostedUrl = "https://old.example/mcp")))
    }

    @Test fun `a gateway phone whose address has failed or been given up has no ready public address`() {
        for (state in listOf(RuntimeHeartbeat.HOSTED_FAILED, RuntimeHeartbeat.HOSTED_GIVEN_UP)) {
            assertNull(PublicAddress.find(sources(gateway, savedHostedUrl = "https://old.example/mcp", hostedState = state)), state)
            assertNull(PublicAddress.find(sources(gateway, savedHostedUrl = "https://old.example/mcp", reportedHostedUrl = "https://h.example/mcp", hostedState = state)), state)
        }
    }

    @Test fun `a gateway phone the relay says no account owns has no ready public address`() {
        assertNull(PublicAddress.find(sources(gateway, savedHostedUrl = "https://old.example/mcp", reportedHostedUrl = "https://h.example/mcp", hostedState = RuntimeHeartbeat.HOSTED_NOT_LINKED)))
    }

    @Test fun `a gateway phone with no reported or saved address has none`() {
        assertNull(PublicAddress.find(sources(gateway)))
    }

    @Test fun `a phone that is not on the gateway has no address even when one was saved or reported`() {
        for (kind in listOf(HostedKind.Off, HostedKind.Unusable)) {
            assertNull(PublicAddress.find(sources(kind, "https://old.example/mcp", "https://h.example/mcp")), kind.toString())
        }
    }
}
