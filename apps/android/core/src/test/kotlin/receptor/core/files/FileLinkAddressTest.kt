package receptor.core.files

import receptor.core.connection.HostedKind
import receptor.core.gateway.GatewayRoute
import receptor.core.http.PublicAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FileLinkAddressTest {
    private val route = GatewayRoute.parse("0123456789ab.${"c".repeat(32)}.")!!
    private val gatewayUrl = "https://mcp.example.test/mcp"
    private val onGateway = HostedKind.Gateway("https://mcp.example.test")
    private val tailnetBase = "http://100.64.0.2:8977"

    private fun sources(kind: HostedKind, reportedHostedUrl: String? = null, savedHostedUrl: String = "") =
        PublicAddress.Sources(kind, savedHostedUrl, reportedHostedUrl)

    @Test fun `a phone on the gateway with a route links through the gateway`() {
        val address = FileLinkAddress.find(sources(onGateway, reportedHostedUrl = gatewayUrl), route, tailnetBase = null)
        assertEquals(FileLinkAddress.Gateway("https://mcp.example.test", route), address)
    }

    @Test fun `the gateway comes before the Tailscale address`() {
        val phone = sources(onGateway, reportedHostedUrl = gatewayUrl)
        assertEquals(FileLinkAddress.Gateway("https://mcp.example.test", route), FileLinkAddress.find(phone, route, tailnetBase))
    }

    @Test fun `a gateway phone the Shell has not given a route links through Tailscale or nowhere`() {
        val phone = sources(onGateway, reportedHostedUrl = gatewayUrl)
        assertNull(FileLinkAddress.find(phone, gatewayRoute = null, tailnetBase = null))
        assertEquals(FileLinkAddress.Direct(tailnetBase), FileLinkAddress.find(phone, null, tailnetBase))
    }

    @Test fun `a gateway address the Shell did not report is not used, even when one was saved`() {
        val saved = sources(onGateway, reportedHostedUrl = null, savedHostedUrl = gatewayUrl)
        assertNull(FileLinkAddress.find(saved, route, tailnetBase = null))
        assertNull(FileLinkAddress.find(sources(onGateway, reportedHostedUrl = ""), route, null))
    }

    @Test fun `a route is not used by a phone that is not on the gateway`() {
        for (kind in listOf(HostedKind.Off, HostedKind.Unusable)) {
            val phone = sources(kind, reportedHostedUrl = gatewayUrl)
            assertNull(FileLinkAddress.find(phone, route, null), kind.toString())
            assertEquals(FileLinkAddress.Direct(tailnetBase), FileLinkAddress.find(phone, route, tailnetBase), kind.toString())
        }
    }

    @Test fun `a phone with no address has none, and a blank Tailscale address is none`() {
        assertNull(FileLinkAddress.find(sources(HostedKind.Off), null, null))
        assertNull(FileLinkAddress.find(sources(HostedKind.Off), null, ""))
        assertNull(FileLinkAddress.find(sources(HostedKind.Off), null, "  "))
    }

    @Test fun `a gateway link puts the routed token in the path of a download and an upload`() {
        val gateway = FileLinkAddress.Gateway("https://mcp.example.test", route)
        assertEquals("https://mcp.example.test/f/${route.prefix}tok/photo.jpg", gateway.buildDownloadUrl("tok", "photo.jpg"))
        assertEquals("https://mcp.example.test/u/${route.prefix}tok", gateway.buildUploadUrl("tok"))
    }

    @Test fun `a direct link puts the token in the path of a download and an upload`() {
        val direct = FileLinkAddress.Direct(tailnetBase)
        assertEquals("$tailnetBase/f/tok/photo.jpg", direct.buildDownloadUrl("tok", "photo.jpg"))
        assertEquals("$tailnetBase/u/tok", direct.buildUploadUrl("tok"))
    }

    private val awkwardNames = mapOf(
        "50%off.pdf" to "50%25off.pdf",
        "a#b.txt" to "a%23b.txt",
        "a?b.txt" to "a%3Fb.txt",
        "naïve café.txt" to "na%C3%AFve%20caf%C3%A9.txt",
        "雪.txt" to "%E9%9B%AA.txt",
        "a b/c.txt" to "a%20b%2Fc.txt",
        "a+b&c=d;e.txt" to "a%2Bb%26c%3Dd%3Be.txt",
        "keep-these_chars.~1.txt" to "keep-these_chars.~1.txt",
        "" to "",
    )

    @Test fun `a gateway link writes the name as one escaped path segment`() {
        val gateway = FileLinkAddress.Gateway("https://mcp.example.test", route)
        for ((name, escaped) in awkwardNames) assertEquals("https://mcp.example.test/f/${route.prefix}tok/$escaped", gateway.buildDownloadUrl("tok", name), name)
    }

    @Test fun `a direct link writes the name as one escaped path segment`() {
        val direct = FileLinkAddress.Direct("https://phone.example.test")
        for ((name, escaped) in awkwardNames) assertEquals("https://phone.example.test/f/tok/$escaped", direct.buildDownloadUrl("tok", name), name)
    }

    @Test fun `only a gateway link has an upload note, and it says the limit`() {
        assertNull(FileLinkAddress.Direct(tailnetBase).uploadNote)
        assertEquals("Uploads through the Receptor address can be up to 4 MB.", FileLinkAddress.Gateway("https://mcp.example.test", route).uploadNote)
    }
}
