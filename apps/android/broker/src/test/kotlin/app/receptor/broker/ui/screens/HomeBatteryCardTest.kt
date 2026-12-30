package app.receptor.broker.ui.screens

import app.receptor.broker.StringsXml
import app.receptor.broker.ui.screens.home.buildBatteryCard
import app.receptor.uikit.page.BannerTone
import kotlin.test.Test
import kotlin.test.assertEquals

class HomeBatteryCardTest {
    private val taps = mutableListOf<String>()

    @Test fun `the background card says why it matters and can be allowed or put away`() {
        val card = buildBatteryCard({ StringsXml.getText(it) }, allow = { taps += "allow" }, notNow = { taps += "not now" })
        assertEquals("Keep Receptor running", card.title)
        assertEquals("Android may pause it, and then agents can't reach this phone.", card.text)
        assertEquals(BannerTone.Ask, card.tone)
        assertEquals(listOf("Allow", "Not now"), card.actions.map { it.text })
        card.actions.forEach { it.onClick() }
        assertEquals(listOf("allow", "not now"), taps)
    }
}
