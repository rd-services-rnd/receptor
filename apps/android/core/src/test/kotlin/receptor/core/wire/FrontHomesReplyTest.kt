package receptor.core.wire

import receptor.core.ReceptorJson
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class FrontHomesReplyTest {
    @Test fun noObjectOrConnectionsFieldMeansNoListing() {
        for (json in listOf("null", "[]", "{}")) {
            assertNull(FrontHomesReply.parse(ReceptorJson.parseToJsonElement(json)))
        }
    }

    @Test fun malformedListingsAreRejected() {
        for (value in listOf("null", "{}", "[7]", "[null]", """[""]""")) {
            val reply = ReceptorJson.parseToJsonElement("""{"front_home_connections":$value}""")
            assertFailsWith<IllegalArgumentException> { FrontHomesReply.parse(reply) }
        }
    }
}
