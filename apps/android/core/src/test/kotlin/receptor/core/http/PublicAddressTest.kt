package receptor.core.http

import java.net.InetAddress
import kotlin.test.Test
import kotlin.test.assertEquals

class PublicAddressTest {
    @Test fun `only addresses that route on the internet count as public`() {
        val cases = mapOf(
            "1.1.1.1" to true,
            "8.8.8.8" to true,
            "100.63.255.255" to true,
            "100.128.0.0" to true,
            "172.32.0.1" to true,
            "2606:4700:4700::1111" to true,
            "::ffff:1.1.1.1" to true,
            "64:ff9b::808:808" to true,
            "0.0.0.0" to false,
            "10.1.2.3" to false,
            "100.64.0.1" to false,
            "100.101.102.103" to false,
            "100.127.255.255" to false,
            "127.0.0.1" to false,
            "169.254.169.254" to false,
            "172.16.0.1" to false,
            "172.31.255.255" to false,
            "192.168.1.1" to false,
            "198.18.0.1" to false,
            "224.0.0.1" to false,
            "255.255.255.255" to false,
            "::" to false,
            "::1" to false,
            "::ffff:127.0.0.1" to false,
            "::ffff:100.100.100.100" to false,
            "::10.0.0.1" to false,
            "64:ff9b::a00:1" to false,
            "fc00::1" to false,
            "fd7a:115c:a1e0::1" to false,
            "fe80::1" to false,
            "ff02::1" to false,
            "2001:db8::1" to false,
            "2001::1" to false,
            "64:ff9b:1::a00:1" to false,
            "100::1" to false,
            "3fff::1" to false,
            "2002:a00:1::" to false,
            "2002:7f00:1::" to false,
            "2002:808:808::" to true,
        )
        for ((address, expected) in cases) {
            assertEquals(expected, isPublicAddress(InetAddress.getByName(address).address), address)
        }
        assertEquals(false, isPublicAddress(ByteArray(5)))
    }
}
