package receptor.core.connect

import kotlin.test.Test
import kotlin.test.assertEquals

class NotificationOfferTest {
    @Test fun `a phone that never answered is offered notifications`() {
        assertEquals(NotificationOffer.OFFER, NotificationOffer.decide(isOn = false, isPermitted = false, wasOffered = false))
    }

    @Test fun `a phone with notifications on is not asked`() {
        assertEquals(NotificationOffer.NOT_NEEDED, NotificationOffer.decide(isOn = true, isPermitted = true, wasOffered = false))
    }

    @Test fun `an answer is never asked for twice`() {
        assertEquals(NotificationOffer.OFF, NotificationOffer.decide(isOn = false, isPermitted = false, wasOffered = true))
    }

    @Test fun `notifications turned off in Android settings are left off`() {
        assertEquals(NotificationOffer.OFF, NotificationOffer.decide(isOn = false, isPermitted = true, wasOffered = false))
    }
}
