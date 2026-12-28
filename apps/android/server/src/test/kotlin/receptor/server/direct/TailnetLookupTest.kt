package receptor.server.direct

import java.net.InetAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TailnetLookupTest {
    private val recorded = mutableListOf<String>()

    private fun address(last: Int) = InetAddress.getByAddress(byteArrayOf(100, 64, 0, last.toByte()))

    private fun find(vararg addresses: Pair<String, List<InetAddress>>) = findTailnetAddress(addresses.toList(), recorded::add)

    @Test fun anAddressFromWifiOrACarrierIsRefusedAndRecorded() {
        assertNull(find("wlan0" to listOf(address(1)), "rmnet_data0" to listOf(address(2))))
        assertEquals(listOf("Address in the Tailscale range refused: not on a VPN interface"), recorded)
    }

    @Test fun theVpnAddressIsUsedEvenWhenAnotherNetworkIsListedFirst() {
        assertEquals("100.64.0.3", find("wlan0" to listOf(address(1)), "tun0" to listOf(address(3))))
        assertEquals(emptyList(), recorded)
    }

    @Test fun aVpnOutsideTheTailscaleRangeIsNotUsed() {
        assertNull(find("tun0" to listOf(InetAddress.getByAddress(byteArrayOf(10, 0, 0, 1)))))
        assertEquals(emptyList(), recorded)
    }
}
