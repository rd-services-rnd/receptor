package receptor.core.connect

import receptor.core.ReceptorJson
import receptor.core.auth.SignInPath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ConnectStepTest {
    @Test fun `trying again after turning down another app connects that app, not the one first chosen`() {
        val step = ConnectStep.AddClient(ConnectClient.CLAUDE, isOnComputer = true)
        assertEquals(step.copy(client = ConnectClient.CHATGPT, isReconnect = true), step.toTryAgain("ChatGPT"))
        assertEquals(step.copy(isReconnect = true), step.toTryAgain("Claude"))
        assertEquals(step.copy(isReconnect = true), step.toTryAgain("An unknown app"))
    }

    @Test fun `only the pages that wait for a sign-in let an app pair`() {
        val waiting = listOf(ConnectStep.AddClient(ConnectClient.CLAUDE), ConnectStep.Tailscale, ConnectStep.LocalAddress, ConnectStep.WebAddress)
        assertEquals(List(4) { true }, waiting.map { it.shouldHoldPairingWindow })
        assertEquals(listOf(false, false), listOf(ConnectStep.OtherWays, ConnectStep.ManageAddress).map { it.shouldHoldPairingWindow })
    }

    @Test fun `an agent reconnects the way it signed in, and through set-up when that was its Receptor address`() {
        assertEquals(ConnectStep.WebAddress, ConnectStep.findReconnect(SignInPath.WebAddress))
        assertEquals(ConnectStep.Tailscale, ConnectStep.findReconnect(SignInPath.Tailnet("100.64.0.9")))
        assertEquals(ConnectStep.LocalAddress, ConnectStep.findReconnect(SignInPath.ThisPhone))
        assertNull(ConnectStep.findReconnect(SignInPath.ReceptorAddress))
        assertNull(ConnectStep.findReconnect(SignInPath.Unknown))
    }

    @Test fun `every saved step still opens`() {
        val saved = mapOf(
            "other_ways" to ConnectStep.OtherWays, "local_address" to ConnectStep.LocalAddress, "manage_address" to ConnectStep.ManageAddress,
            "web_address" to ConnectStep.WebAddress, "tailscale" to ConnectStep.Tailscale,
        )
        saved.forEach { (name, step) ->
            assertEquals(step, ReceptorJson.decodeFromString(ConnectStep.serializer(), """{"type":"$name"}"""), name)
        }
    }
}
