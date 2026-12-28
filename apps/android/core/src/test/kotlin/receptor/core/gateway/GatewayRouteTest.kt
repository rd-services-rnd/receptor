package receptor.core.gateway

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class GatewayRouteTest {
    private val prefix = "0123456789ab.${"c".repeat(32)}."

    @Test fun `a routing prefix is a phone id, a tag and a closing dot`() {
        assertEquals(prefix, GatewayRoute.parse(prefix)!!.prefix)
    }

    @Test fun `a value is routed by putting the prefix in front of it`() {
        assertEquals("${prefix}link-token_1", GatewayRoute.parse(prefix)!!.buildRouted("link-token_1"))
    }

    @Test fun `text that is not exactly a prefix is not one`() {
        for (bad in listOf("", "0123456789ab", "0123456789ab.", "0123456789ab.${"c".repeat(32)}", "${prefix}x", " $prefix", "$prefix\n", "0123456789ab.${"C".repeat(32)}.", "0123456789abc.${"c".repeat(32)}.", "0123456789ab.${"c".repeat(31)}.")) {
            assertNull(GatewayRoute.parse(bad), bad)
        }
        assertNotNull(GatewayRoute.parse(prefix))
    }
}
