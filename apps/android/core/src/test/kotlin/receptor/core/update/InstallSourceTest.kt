package receptor.core.update

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class InstallSourceTest {
    @Test fun anAppInstalledByGooglePlayPointsAtGooglePlay() {
        assertEquals(InstallSource.GOOGLE_PLAY, InstallSource.of("com.android.vending"))
    }

    @Test fun anyOtherInstallerPointsAtReceptorSh() {
        listOf(null, "", "com.google.android.packageinstaller", "com.android.shell", "com.android.vending.extra").forEach {
            assertEquals(InstallSource.RECEPTOR_SH, InstallSource.of(it))
        }
    }

    @Test fun `Play links and update text omit the website install page`() {
        with(InstallSource.GOOGLE_PLAY) {
            listOf(receptorPage, connectionServicePage, hint, checkLine).filterNotNull().forEach {
                assertFalse(it.contains("receptor.sh/install", ignoreCase = true))
            }
        }
    }

    @Test fun eachSourceLinksToItsOwnPages() {
        assertEquals("https://receptor.sh/install", InstallSource.RECEPTOR_SH.receptorPage)
        assertEquals("https://play.google.com/store/apps/details?id=app.receptor.broker", InstallSource.GOOGLE_PLAY.receptorPage)
        assertEquals(null, InstallSource.GOOGLE_PLAY.connectionServicePage)
    }
}
