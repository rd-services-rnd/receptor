package receptor.core.connection

import kotlin.test.Test
import kotlin.test.assertEquals

class HostedKindTest {
    private fun parse(kind: String?, url: String?) = HostedKind.parse(kind, url) {}

    @Test fun `a gateway keeps accepting its existing host forms`() {
        for (host in listOf("localhost", "127.0.0.1", "[::1]", "example.test.")) {
            val base = "https://$host"
            assertEquals(HostedKind.Gateway(base), parse("gateway", base))
        }
    }

    @Test fun `a missing or empty stored kind is off, whatever address is stored`() {
        for (url in listOf(null, "", "https://mcp.example.test")) {
            assertEquals(HostedKind.Off, parse(null, url), url.toString())
            assertEquals(HostedKind.Off, parse("", url), url.toString())
        }
    }

    @Test fun `the gateway kind carries its address as an https origin`() {
        assertEquals(HostedKind.Gateway("https://mcp.example.test"), parse("gateway", "https://mcp.example.test/"))
        assertEquals(HostedKind.Gateway("https://mcp.example.test"), parse("gateway", " https://MCP.example.test "))
    }

    @Test fun `an unknown kind or a gateway address that is not a bare https origin starts nothing`() {
        assertEquals(HostedKind.Unusable, parse("private", "https://mcp.example.test"))
        assertEquals(HostedKind.Unusable, parse(" ", "https://mcp.example.test"))
        for (url in listOf(null, "", "http://mcp.example.test", "mcp.example.test", "https://mcp.example.test/mcp", "https://a@mcp.example.test",
            "https://mcp.example.test:8443", "https://mcp.example.test?x=1", "https://mcp.example.test#x", "https://")) {
            assertEquals(HostedKind.Unusable, parse("gateway", url), url.toString())
        }
    }

    @Test fun `the stored kind keeps its stored name`() {
        assertEquals("gateway", HostedKind.GATEWAY)
    }
}
