package app.receptor.broker.ui

import app.receptor.broker.StringsXml
import receptor.core.policy.InternetAccess
import kotlin.test.Test
import kotlin.test.assertEquals

class InternetAccessTextTest {
    private val getText: (Int, List<Any>) -> String = { id, args -> String.format(StringsXml.getText(id), *args.toTypedArray()) }

    @Test fun eachInternetSettingHasOneLabel() {
        assertEquals(
            listOf("Off", "Allowed sites", "Any site"),
            InternetAccess.entries.map { getText(toInternetLabel(it), emptyList()) },
        )
    }

    @Test fun theValueCountsAllowedSitesAndNamesTheOtherSettingsByLabel() {
        assertEquals("Off", toInternetValue(InternetAccess.OFF, 4, getText))
        assertEquals("Allowed sites (4)", toInternetValue(InternetAccess.ALLOWED_SITES, 4, getText))
        assertEquals("Allowed sites (0)", toInternetValue(InternetAccess.ALLOWED_SITES, 0, getText))
        assertEquals("Any site", toInternetValue(InternetAccess.ANY_SITE, 4, getText))
    }
}
