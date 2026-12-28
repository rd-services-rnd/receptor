package receptor.core.http

import kotlin.test.Test
import kotlin.test.assertEquals

class TailnetAddressTest {
    @Test
    fun `only addresses in 100 64 0 0 slash 10 are on the tailnet`() {
        val cases = mapOf(
            "100.63.255.255" to false,
            "100.64.0.0" to true,
            "100.100.1.2" to true,
            "100.127.255.255" to true,
            "100.128.0.0" to false,
            "101.64.0.1" to false,
            "127.0.0.1" to false,
            "100.64.x.1.2" to false,
            "100.64.999.999" to false,
            "+100.64.1.1" to false,
            "100.64.1. 1" to false,
            "100.64.1" to false,
            "100.64.x.1" to false,
            "fd7a:115c:a1e0::1" to false,
            "" to false,
        )
        assertEquals(cases, cases.mapValues { isTailnetAddress(it.key) })
    }
}
