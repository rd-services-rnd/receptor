package app.receptor.broker.ui.screens

import app.receptor.broker.approval.MissedRequest
import app.receptor.broker.R
import app.receptor.broker.StringsXml
import app.receptor.uikit.page.BannerTone
import kotlin.test.Test
import kotlin.test.assertEquals
import app.receptor.broker.ui.screens.home.buildMissedRequestsBanner

class MissedRequestBannerTest {
    private fun text(id: Int, args: List<Any>): String = StringsXml.getText(id).format(*args.toTypedArray())

    private val latest = MissedRequest("Claude", "09:12", "Send a text to Bob")

    @Test fun `one missed request is a past event in the neutral tone that can be dismissed`() {
        var dismissed = 0
        val banner = buildMissedRequestsBanner(latest, count = 1, dismissAll = { dismissed++ }, getText = ::text)
        assertEquals("You missed a request", banner.title)
        assertEquals("Claude asked to send a text to Bob at 09:12. Nothing was done.", banner.text)
        assertEquals(BannerTone.Info, banner.tone)
        assertEquals(listOf("Dismiss"), banner.actions.map { it.text })
        banner.actions.single().onClick()
        assertEquals(1, dismissed)
    }

    @Test fun `several missed requests are counted in one banner that names the latest`() {
        val banner = buildMissedRequestsBanner(latest, count = 3, dismissAll = {}, getText = ::text)
        assertEquals("You missed 3 requests", banner.title)
        assertEquals("Most recently, Claude asked to send a text to Bob at 09:12. Nothing was done.", banner.text)
        assertEquals(BannerTone.Info, banner.tone)
        assertEquals(listOf("Dismiss"), banner.actions.map { it.text })
    }

    @Test fun `the notification and the card say one missed request in the same words`() {
        val banner = buildMissedRequestsBanner(latest, count = 1, dismissAll = {}, getText = ::text)
        assertEquals(text(R.string.common_missed_requests_one, emptyList()), banner.title)
        assertEquals(latest.toText(::text), banner.text)
    }
}
