package receptor.core.connection

import receptor.core.connection.AddressCheck.State
import receptor.core.gateway.GatewayAccount
import receptor.core.gateway.GatewayGrant
import receptor.core.gateway.GatewaySignIn
import receptor.core.wire.RuntimeHeartbeat
import kotlin.test.Test
import kotlin.test.assertEquals

class AddressCheckTest {
    private val gateway = HostedKind.Gateway("https://mcp.example.test")

    @Test fun `the reported hosted state becomes ready, connecting, failed or off`() {
        val cases = mapOf("asleep" to State.READY, "connecting" to State.CONNECTING, "failed" to State.FAILED, "off" to State.OFF, "given-up" to State.OFF)
        for ((hosted, state) in cases) assertEquals(state, AddressCheck.build(hosted, gateway, hasAddress = true).state, hosted)
    }

    @Test fun `an address the relay says no account owns is not linked and offers no sign-in`() {
        for (hasAddress in listOf(true, false)) {
            val check = AddressCheck.build(RuntimeHeartbeat.HOSTED_NOT_LINKED, gateway, hasAddress)
            assertEquals(AddressCheck(State.NOT_LINKED, isSignInOffered = false), check, "hasAddress=$hasAddress")
        }
    }

    @Test fun `the receptor address offers sign-in only when it has no address and is off or failed`() {
        for (hosted in listOf("off", "failed", "given-up")) {
            assertEquals(true, AddressCheck.build(hosted, gateway, hasAddress = false).isSignInOffered, hosted)
            assertEquals(false, AddressCheck.build(hosted, gateway, hasAddress = true).isSignInOffered, hosted)
        }
        for (hosted in listOf("asleep", "connecting")) assertEquals(false, AddressCheck.build(hosted, gateway, hasAddress = false).isSignInOffered, hosted)
    }

    @Test fun `a pending granted sign-in or active give-up does not offer sign-in from the address check`() {
        val granted = GatewaySignIn.Confirming(
            GatewayGrant.parse("user_owner1.${"c".repeat(64)}")!!,
            "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk",
            GatewayAccount.parse("owner@example.com")!!,
            1_000L,
            1_000L,
        ).toGranted()
        assertEquals(false, AddressCheck.build(RuntimeHeartbeat.HOSTED_OFF, gateway, hasAddress = false, signIn = granted).isSignInOffered)
        assertEquals(false, AddressCheck.build(RuntimeHeartbeat.HOSTED_FAILED, gateway, hasAddress = false, isGivingUp = true).isSignInOffered)
    }

    @Test fun `a phone that is not on the Receptor address is never offered sign-in from the check`() {
        for (kind in listOf(HostedKind.Off, HostedKind.Unusable)) assertEquals(false, AddressCheck.build("off", kind, hasAddress = false).isSignInOffered, kind.toString())
    }
}
