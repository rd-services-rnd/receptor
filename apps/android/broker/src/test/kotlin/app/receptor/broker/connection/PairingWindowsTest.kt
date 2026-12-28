package app.receptor.broker.connection

import receptor.core.Clock
import receptor.core.connect.ConnectClient
import receptor.core.connect.ConnectStep
import kotlin.test.Test
import kotlin.test.assertEquals

class PairingWindowsTest {
    private val windows = PairingWindows(Clock { 0 })

    @Test fun `the terminal page opens pairing to this phone only`() {
        assertEquals(listOf(windows.thisPhone), windows.listFor(ConnectStep.LocalAddress))
    }

    @Test fun `the other sign-in pages keep the windows they had`() {
        assertEquals(listOf(windows.everyDirectRoute), windows.listFor(ConnectStep.Tailscale))
        assertEquals(listOf(windows.everyDirectRoute), windows.listFor(ConnectStep.AddClient(ConnectClient.CLAUDE)))
        assertEquals(listOf(windows.everyDirectRoute, windows.webAddress), windows.listFor(ConnectStep.WebAddress))
        assertEquals(emptyList(), windows.listFor(ConnectStep.OtherWays))
    }
}
