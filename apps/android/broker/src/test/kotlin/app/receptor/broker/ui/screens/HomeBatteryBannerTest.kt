package app.receptor.broker.ui.screens

import app.receptor.broker.StringsXml
import app.receptor.broker.ui.screens.home.buildBatteryBanner
import app.receptor.uikit.page.BannerTone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class HomeBatteryBannerTest {
    private var fixes = 0

    private fun banner(isUnrestricted: Boolean) = buildBatteryBanner(isUnrestricted, { StringsXml.getText(it) }) { fixes++ }

    @Test fun `no banner is shown when the battery is unrestricted`() {
        assertNull(banner(isUnrestricted = true))
    }

    @Test fun `an optimised battery warns and offers the fix`() {
        val card = assertNotNull(banner(isUnrestricted = false))
        assertEquals("Android may stop Receptor in the background.", card.title)
        assertNull(card.text)
        assertEquals(BannerTone.Ask, card.tone)
        assertEquals("Fix", card.actions.single().text)
        card.actions.single().onClick()
        assertEquals(1, fixes)
    }
}
