package app.receptor.broker.ui.screens

import app.receptor.broker.ui.screens.connect.HandOff
import kotlin.test.Test
import kotlin.test.assertEquals
import receptor.core.connect.NotificationOffer

class HandOffTest {
    private val events = mutableListOf<String>()

    private fun handOff(offer: NotificationOffer) =
        HandOff(offer, keepOffered = { events += "kept" }, ask = { events += "asked" }, leave = { events += "left" })

    @Test fun `notifications are asked for before Receptor is left`() {
        handOff(NotificationOffer.OFFER).start()
        assertEquals(listOf("kept", "asked"), events)
    }

    @Test fun `a second tap does not ask again or leave early`() {
        handOff(NotificationOffer.OFFER).run { start(); start() }
        assertEquals(listOf("kept", "asked"), events)
    }

    @Test fun `someone who has answered goes straight to their app`() {
        listOf(NotificationOffer.NOT_NEEDED, NotificationOffer.OFF).forEach { handOff(it).start() }
        assertEquals(listOf("left", "left"), events)
    }
}
