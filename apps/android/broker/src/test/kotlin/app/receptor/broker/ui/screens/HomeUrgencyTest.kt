package app.receptor.broker.ui.screens

import app.receptor.broker.ui.screens.home.NeedsYou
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
}
