package app.receptor.broker

import app.receptor.broker.approval.Approvals
import receptor.core.auth.SignInPath
import kotlin.test.Test
import kotlin.test.assertEquals

class ApprovalsViaTest {
    private val receptorHosts = setOf("mcp.receptorrelay.com")

    @Test fun aSignInThroughTheGatewaySaysTheReceptorAddress() {
        assertEquals("Your Receptor address: mcp.receptorrelay.com", Approvals.viaOf("https://mcp.receptorrelay.com", SignInPath.ReceptorAddress, receptorHosts))
    }

    @Test fun aSignInFromThisPhoneSaysThisPhone() {
        assertEquals("This phone", Approvals.viaOf("http://127.0.0.1:8977", SignInPath.ThisPhone, receptorHosts))
        assertEquals("This phone", Approvals.viaOf("http://localhost:8977", SignInPath.ThisPhone, receptorHosts))
    }

    @Test fun aTailnetPeerThatNamesALoopbackHostIsNotThisPhone() {
        val peer = SignInPath.Tailnet("100.64.0.9")
        assertEquals("Tailscale: 100.64.0.9", Approvals.viaOf("http://127.0.0.1:8977", peer, receptorHosts))
        assertEquals("Tailscale: 100.64.0.9", Approvals.viaOf("http://localhost:8977", peer, receptorHosts))
    }

    @Test fun aTailnetPeerIsLabelledTailscaleWhateverNameItUsed() {
        val peer = SignInPath.Tailnet("100.64.0.9")
        val cases = mapOf(
            "http://phone.example.ts.net:8977" to "Tailscale: phone.example.ts.net",
            "http://100.101.102.103:8977" to "Tailscale: 100.101.102.103",
            "http://phone:8977" to "Tailscale: phone",
        )
        cases.forEach { (issuer, want) -> assertEquals(want, Approvals.viaOf(issuer, peer, receptorHosts), issuer) }
    }

    @Test fun anUnknownPathNeverClaimsThisPhone() {
        val cases = mapOf(
            "" to "",
            "http://127.0.0.1:8765" to "127.0.0.1",
            "https://phone.example.com" to "phone.example.com",
            "https://mcp.receptorrelay.com" to "Your Receptor address: mcp.receptorrelay.com",
        )
        cases.forEach { (issuer, want) -> assertEquals(want, Approvals.viaOf(issuer, SignInPath.Unknown, receptorHosts), issuer) }
    }
}
