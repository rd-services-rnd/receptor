package receptor.server.files

import receptor.core.files.FileLinkAddress
import receptor.core.gateway.GatewayRoute
import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FileLinkNamesTest {
    private val route = GatewayRoute.parse("0123456789ab.${"c".repeat(32)}.")!!
    private val names = listOf("50%off.pdf", "a#b.txt", "a?b.txt", "naïve café.txt", "雪.txt", "a b/c.txt", "a+b&c=d;e.txt", "100%.txt", "%41.txt")
    private val addresses = listOf(FileLinkAddress.Direct("https://phone.example.test"), FileLinkAddress.Gateway("https://mcp.example.test", route))

    private fun pathTheRelayHandsThePhone(url: String): String {
        val uri = URI(url)
        assertNull(uri.rawQuery, "the name leaked into the query of $url")
        assertNull(uri.rawFragment, "the name leaked into the fragment of $url")
        return uri.rawPath.replace(route.prefix, "")
    }

    @Test fun `every address type writes a name that the phone's matcher reads back whole`() {
        for (address in addresses) for (name in names) {
            val match = checkNotNull(FileLinkPath.find("GET", pathTheRelayHandsThePhone(address.buildDownloadUrl("tok", name)))) { "$address $name" }
            assertEquals(FileLinkRoute.DOWNLOAD, match.route)
            assertEquals("tok", match.token)
            assertEquals(name, match.name, "$address $name")
        }
    }

    @Test fun `a link name written for an upload path is read back whole by the upload routes too`() {
        for (name in names) {
            val path = pathTheRelayHandsThePhone(addresses.first().buildDownloadUrl("tok", name)).replaceFirst("/f/", "/u/")
            assertEquals(name, FileLinkPath.find("PUT", path)?.name, name)
            assertEquals(name, FileLinkPath.find("POST", path)?.name, name)
        }
    }
}
