package receptor.core.connect

import kotlin.test.Test
import kotlin.test.assertEquals

class TailscaleStatusTest {
    @Test fun tailscaleThatIsNotInstalledIsMissingEvenWithAnAddressLeftOver() {
        assertEquals(TailscaleStatus.MISSING, TailscaleStatus.decide(isInstalled = false, tailnetIp = null))
        assertEquals(TailscaleStatus.MISSING, TailscaleStatus.decide(isInstalled = false, tailnetIp = "100.64.0.9"))
    }

    @Test fun installedTailscaleIsOffUntilItGivesThePhoneAnAddress() {
        assertEquals(TailscaleStatus.OFF, TailscaleStatus.decide(isInstalled = true, tailnetIp = null))
        assertEquals(TailscaleStatus.CONNECTED, TailscaleStatus.decide(isInstalled = true, tailnetIp = "100.64.0.9"))
    }
}
