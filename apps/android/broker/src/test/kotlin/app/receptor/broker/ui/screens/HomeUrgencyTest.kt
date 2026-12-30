package app.receptor.broker.ui.screens

import app.receptor.broker.ui.screens.home.HomeNeeds
import app.receptor.broker.ui.screens.home.Need
import app.receptor.broker.ui.screens.home.NeedsYou
import app.receptor.broker.ui.screens.home.RiskCardContent
import app.receptor.broker.ui.screens.home.listByUrgency
import app.receptor.uikit.page.BannerTone
import receptor.core.activity.Fix
import kotlin.test.Test
import kotlin.test.assertEquals

class HomeUrgencyTest {
    private fun card(title: String, tone: BannerTone = BannerTone.Ask, fix: Fix? = null) = NeedsYou(title, tone = tone, actions = emptyList(), fix = fix)

    @Test fun `a waiting request comes first, then danger, then the rest in order`() {
        val cards = listOf(
            card("missed", BannerTone.Info),
            card("setup"),
            card("signed out", BannerTone.Danger),
            card("notifications"),
            card("request", fix = Fix.Review("one")),
        )
        assertEquals(listOf("request", "signed out", "setup", "notifications", "missed"), listByUrgency(cards).map { it.title })
    }

    @Test fun `someone waiting for an answer comes before broken things and unfinished set-up`() {
        val cards = listOf(
            card("setup").copy(need = Need.SET_UP),
            card("signed out", BannerTone.Danger),
            card("file").copy(need = Need.REQUEST),
        )
        assertEquals(listOf("file", "signed out", "setup"), listByUrgency(cards).map { it.title })
    }

    @Test fun `Home shows one thing and counts the rest`() {
        val risk = RiskCardContent("risk", "", isHigh = true, actions = emptyList())
        val request = card("request", fix = Fix.Review("one"))
        val ask = card("ask")
        assertEquals(HomeNeeds(listOf(request), null, hidden = 2), HomeNeeds.build(listOf(ask, request), risk, showsAll = false))
        assertEquals(HomeNeeds(emptyList(), risk, hidden = 1), HomeNeeds.build(listOf(ask), risk, showsAll = false))
        assertEquals(HomeNeeds(listOf(ask), null, hidden = 0), HomeNeeds.build(listOf(ask), null, showsAll = false))
        assertEquals(HomeNeeds(listOf(request, ask), risk, hidden = 0), HomeNeeds.build(listOf(ask, request), risk, showsAll = true))
        assertEquals(HomeNeeds(emptyList(), null, hidden = 0), HomeNeeds.build(emptyList(), null, showsAll = false))
    }
}
