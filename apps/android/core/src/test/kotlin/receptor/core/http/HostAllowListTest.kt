package receptor.core.http

import receptor.core.wire.TrafficPath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HostAllowListTest {
    private val hosts = HostAllowList.build(8977, "100.101.102.103", "phone.tailnet-name.ts.net.")

    private fun input(peer: String, host: String) = HttpOriginInput.parse(peer, host)

    private fun admitted(base: String, path: TrafficPath) = HostAdmission.Admitted(base, path)

    @Test fun `loopback and tailnet names on the server port are admitted with a base built from the list`() {
        assertEquals(admitted("http://127.0.0.1:8977", TrafficPath.LOCAL), hosts.admit(input("127.0.0.1", "127.0.0.1:8977")))
        assertEquals(admitted("http://localhost:8977", TrafficPath.LOCAL), hosts.admit(input("127.0.0.1", "LocalHost:8977")))
        assertEquals(admitted("http://100.101.102.103:8977", TrafficPath.TAILNET), hosts.admit(input("100.64.0.9", "100.101.102.103:8977")))
        assertEquals(admitted("http://phone.tailnet-name.ts.net:8977", TrafficPath.TAILNET), hosts.admit(input("100.64.0.9", "phone.tailnet-name.ts.net:8977")))
    }

    @Test fun `unknown names, other ports and rebinding names are refused`() {
        val refused = listOf(
            input("127.0.0.1", "evil.example:8977"),
            input("127.0.0.1", "127.0.0.1:8978"),
            input("127.0.0.1", "localhost"),
            input("100.64.0.9", "rebind.attacker.example:8977"),
            input("192.168.1.5", "100.101.102.103:8977.evil.example"),
            input("127.0.0.1", "localhost:x"),
            input("127.0.0.1", ""),
        )
        for (request in refused) assertEquals(HostAdmission.Refused, hosts.admit(request), request.requestHost)
    }

    @Test fun `a public https name is refused from loopback and from the tailnet`() {
        for (peer in listOf("127.0.0.1", "100.64.0.9")) {
            for (host in listOf("mcp.example.test", "mcp.example.test:443", "https://mcp.example.test", "t-7.tunnels.example")) {
                assertEquals(HostAdmission.Refused, hosts.admit(input(peer, host)), "$peer $host")
            }
        }
    }

    @Test fun `the short tailnet name is admitted only from tailnet peers`() {
        assertEquals(admitted("http://phone:8977", TrafficPath.TAILNET), hosts.admit(input("100.64.0.9", "phone:8977")))
        assertEquals(admitted("http://phone:8977", TrafficPath.TAILNET), hosts.admit(input("100.64.0.9", "PHONE:8977")))
        val refused = listOf(
            input("127.0.0.1", "phone:8977"),
            input("192.168.1.5", "phone:8977"),
            input("100.64.0.9", "phone:8978"),
            input("100.64.0.9", "tailnet-name:8977"),
            input("100.64.0.9", "other:8977"),
            input("100.64.0.9", "100:8977"),
        )
        for (request in refused) assertEquals(HostAdmission.Refused, hosts.admit(request), request.requestHost)
    }

    @Test fun `origins must name a host on the list`() {
        for (origin in listOf("http://127.0.0.1:8977", "http://localhost:8977/", "http://phone.tailnet-name.ts.net:8977")) {
            assertTrue(hosts.isOriginAllowed(origin), origin)
        }
        for (origin in listOf("null", "http://evil.example", "https://mcp.example.test", "https://t-7.tunnels.example", "http://127.0.0.1:8978", "https://localhost:8977")) {
            assertFalse(hosts.isOriginAllowed(origin), origin)
        }
    }
}
