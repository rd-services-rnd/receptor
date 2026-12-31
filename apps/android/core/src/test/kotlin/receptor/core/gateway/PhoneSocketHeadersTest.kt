package receptor.core.gateway

import kotlin.test.Test
import kotlin.test.assertEquals

class PhoneSocketHeadersTest {
    @Test fun `a clean version and name are sent as they are`() {
        val headers = PhoneSocketHeaders.of("0.3.975", "Pixel 9")
        assertEquals(listOf("receptor-platform" to "android", "receptor-app-version" to "0.3.975", "receptor-device-name" to "Pixel 9"), headers.toPairs())
    }

    @Test fun `a name keeps only printable ASCII, single spaces and 64 characters`() {
        assertEquals("Sams Pixel", PhoneSocketHeaders.of(null, " Sam\u2019s   Pixel \u202E").deviceName)
        assertEquals("Galaxy Tab", PhoneSocketHeaders.of(null, "Galaxy\nTab").deviceName)
        assertEquals(64, PhoneSocketHeaders.of(null, "a".repeat(100)).deviceName?.length)
        assertEquals(null, PhoneSocketHeaders.of(null, "\uD83D\uDCF1 \u202E").deviceName)
    }

    @Test fun `a version that wouldn't read cleanly on the relay isn't sent`() {
        for (bad in listOf("", " 0.3", "0.3 beta", "x".repeat(33), "1.0\n")) {
            assertEquals(null, PhoneSocketHeaders.of(bad, null).appVersion, bad)
        }
        assertEquals(listOf("receptor-platform" to "android"), PhoneSocketHeaders.of(null, null).toPairs())
    }
}
