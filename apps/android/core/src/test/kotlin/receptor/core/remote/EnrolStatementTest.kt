package receptor.core.remote

import receptor.core.gateway.GatewayAccount
import receptor.core.gateway.GatewayGrant
import receptor.core.gateway.GatewaySignIn
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class EnrolStatementTest {
    private val vector = RelayEnrolTestVector
    private val verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"

    @Test
    fun `the relay's shared vector gives the five lines the relay signs`() {
        val grant = assertNotNull(GatewayGrant.parse(vector.GRANT))
        val account = assertNotNull(GatewayAccount.parse(vector.ACCOUNT))
        assertEquals("user_owner1." + "c".repeat(64), vector.GRANT)
        assertEquals("receptor-relay-v1\nenrol\nE9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM\nuser_owner1.${"c".repeat(64)}\nowner@example.com", vector.STATEMENT)
        assertContentEquals(vector.STATEMENT.toByteArray(Charsets.UTF_8), EnrolStatement.build(vector.CHALLENGE, grant, account))
    }

    @Test
    fun `the vector's challenge is the one the phone's own verifier gives`() {
        assertEquals(vector.CHALLENGE, GatewaySignIn.buildChallenge(verifier))
    }

    @Test
    fun `an account is signed as written, with its punctuation`() {
        val grant = assertNotNull(GatewayGrant.parse(vector.GRANT))
        val account = assertNotNull(GatewayAccount.parse("o'brien+receptor@example.com"))
        val lines = EnrolStatement.build(vector.CHALLENGE, grant, account).toString(Charsets.UTF_8).split("\n")
        assertEquals(listOf("receptor-relay-v1", "enrol", vector.CHALLENGE, vector.GRANT, "o'brien+receptor@example.com"), lines)
    }

    @Test
    fun `every relay statement starts with the same label and its purpose`() {
        assertEquals("receptor-relay-v1\nthing\na\nb", RelayStatement.build("thing", "a", "b").toString(Charsets.UTF_8))
        assertEquals(RelayNarrowTestVector.STATEMENT, NarrowStatement.build(RelayNarrowTestVector.PHONE, RelayNarrowTestVector.SEQ, RelayNarrowTestVector.NARROWING).toString(Charsets.UTF_8))
    }
}
