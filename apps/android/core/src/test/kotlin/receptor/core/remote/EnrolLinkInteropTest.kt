package receptor.core.remote

import receptor.core.gateway.GatewaySignIn
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class EnrolLinkInteropTest {
    private val relaySignature = "UW8dj-N-jkmdQSCL0GiPeWJiVYlh7_bU9HFcgcR56f1foWwzRukPeISKDmB25DKRkWYNWdoDG4bVKu2fTH5-LQ"
    private val grant = "user_owner1.${"c".repeat(64)}"
    private val address = "app.receptor.broker://enrol?enrolGrant=$grant&account=owner%40example.com&signature=$relaySignature"

    @Test fun `a link the relay signed over the shared vector is accepted for the sign-in that made its challenge`() {
        val started = GatewaySignIn.start("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk", 1_000L)
        val link = GatewaySignIn.parseAppAddress(address)!!
        val verdict = EnrolLinkCheck.check(started, link, 1_000L, RelayNarrowKey.parse(RelayNarrowTestVector.PUBLIC_KEY))
        val confirm = assertIs<EnrolLinkCheck.Verdict.Confirm>(verdict)
        assertEquals("owner@example.com", confirm.confirming.account.value)
        assertEquals(grant, confirm.confirming.grant.value)
    }
}
