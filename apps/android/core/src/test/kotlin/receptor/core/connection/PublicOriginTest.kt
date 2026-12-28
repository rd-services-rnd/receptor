package receptor.core.connection

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PublicOriginTest {
    @Test fun `a direct address and a gateway share the same canonical HTTPS base`() {
        val url = " https://PHONE-1.Example.test/ "
        val origin = assertNotNull(PublicOrigin.findDirect(url) {})
        assertEquals("phone-1.example.test", origin.host)
        assertEquals("https://phone-1.example.test", origin.base)
        assertEquals(HostedKind.Gateway(origin.base), HostedKind.parse("gateway", url) {})
    }

    @Test fun `only a bare DNS name on the default HTTPS service can be a direct address`() {
        for (url in listOf(
            null, "", "http://phone.test", "phone.test", "https://localhost", "https://127.0.0.1", "https://[::1]",
            "https://*.test", "https://a..test", "https://phone.test.", "https://phone.test:", "https://phone.test:443",
            "https://phone.test:8443", "https://a@phone.test", "https://phone.test/mcp", "https://phone.test//",
            "https://phone.test?", "https://phone.test#", "https://phöne.test", "https://${"a".repeat(64)}.test",
            "https://${"abc.".repeat(63)}test",
        )) assertNull(PublicOrigin.findDirect(url) {}, url)
    }

    @Test fun `malformed input records one failure without the address`() {
        val failures = mutableListOf<String>()
        assertNull(PublicOrigin.findDirect("https://bad host.test", failures::add))
        assertEquals(listOf("Invalid HTTPS origin"), failures)
    }
}
