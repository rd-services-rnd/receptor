package receptor.core.gateway

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GatewayAccountTest {
    private fun codes(text: String) = text.map { "%04X".format(it.code) }.joinToString(" ")

    @Test
    fun `every accepted string in the shared vector is the expected account`() {
        for ((input, expected) in AccountTestVector.accepted) assertEquals(expected, GatewayAccount.parse(input)?.value, codes(input))
    }

    @Test
    fun `every refused string in the shared vector is not an account`() {
        for (input in AccountTestVector.refused) assertNull(GatewayAccount.parse(input), codes(input))
    }

    @Test
    fun `no text is not an account`() {
        assertNull(GatewayAccount.parse(null))
    }
}
