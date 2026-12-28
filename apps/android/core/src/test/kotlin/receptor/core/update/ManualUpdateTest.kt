package receptor.core.update

import kotlin.test.Test
import kotlin.test.assertEquals

class ManualUpdateTest {
    @Test fun `a sideloaded app tells agents the owner installs new versions from receptor sh`() {
        val source = InstallSource.RECEPTOR_SH
        assertEquals("Receptor doesn't update itself. The owner installs new versions from receptor.sh/install.", source.checkLine)
        assertEquals("The owner installs new versions from receptor.sh/install.", source.hint)
        assertEquals("https://receptor.sh/install", source.receptorPage)
        assertEquals("https://receptor.sh/install#connection-service", source.connectionServicePage)
    }

    @Test fun `an app from Google Play tells agents Google Play keeps Receptor up to date`() {
        val source = InstallSource.GOOGLE_PLAY
        assertEquals("Google Play keeps Receptor up to date.", source.checkLine)
        assertEquals("Google Play updates Receptor.", source.hint)
        assertEquals("https://play.google.com/store/apps/details?id=app.receptor.broker", source.receptorPage)
        assertEquals(null, source.connectionServicePage)
    }

    @Test fun `update install says Receptor doesn't install updates itself`() {
        assertEquals("Receptor doesn't install updates itself.", ManualUpdate.INSTALL_REFUSED)
    }
}
