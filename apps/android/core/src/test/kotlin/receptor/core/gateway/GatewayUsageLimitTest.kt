package receptor.core.gateway

import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GatewayUsageLimitTest {
    private val failures = mutableListOf<String>()

    @Test fun `the relay's usage line is read as the limit it reached`() {
        val input = GatewayInput.parse("""{"t":"limit","limit":"requests-per-day","used":2000,"allowed":2000,"resetsInSeconds":3600}""", failures::add)
        assertEquals(GatewayInput.UsageLimit(GatewayUsageLimit(GatewayUsageLimit.Limit.REQUESTS_PER_DAY, 2000, 2000, 3600)), input)
        assertEquals(emptyList(), failures)
    }

    @Test fun `the monthly data limit is read too`() {
        val input = GatewayInput.parse("""{"t":"limit","limit":"bytes-per-month","used":1000000001,"allowed":1000000000,"resetsInSeconds":86400}""", failures::add)
        assertEquals(GatewayInput.UsageLimit(GatewayUsageLimit(GatewayUsageLimit.Limit.BYTES_PER_MONTH, 1_000_000_001, 1_000_000_000, 86_400)), input)
    }

    @Test fun `a usage line with an unknown limit or a bad number is invalid and recorded`() {
        for (text in listOf(
            """{"t":"limit","limit":"tokens-per-hour","used":1,"allowed":1,"resetsInSeconds":1}""",
            """{"t":"limit","limit":"requests-per-day","used":"1","allowed":1,"resetsInSeconds":1}""",
            """{"t":"limit","limit":"requests-per-day","used":-1,"allowed":1,"resetsInSeconds":1}""",
            """{"t":"limit","limit":"requests-per-day","used":1.5,"allowed":1,"resetsInSeconds":1}""",
            """{"t":"limit","limit":"requests-per-day","used":1,"allowed":1}""",
        )) {
            assertEquals(GatewayInput.Invalid, GatewayInput.parse(text, failures::add), text)
        }
        assertEquals(List(5) { "Invalid gateway frame" }, failures)
    }

    @Test fun `the usage line crosses the wire to the broker unchanged`() {
        val limit = GatewayUsageLimit(GatewayUsageLimit.Limit.BYTES_PER_MONTH, 5, 4, 3)
        assertEquals(limit, GatewayUsageLimit.parse(limit.toWire()))
        assertEquals(mapOf("limit" to "bytes-per-month", "used" to "5", "allowed" to "4", "resetsInSeconds" to "3"),
            limit.toWire().mapValues { (it.value as JsonPrimitive).content })
        assertNull(GatewayUsageLimit.parse(kotlinx.serialization.json.JsonObject(emptyMap())))
    }

    @Test fun `each limit keeps the relay's name`() {
        assertEquals(listOf("requests-per-day", "bytes-per-month"), GatewayUsageLimit.Limit.entries.map { it.wireName })
    }
}
