package app.receptor.module.pin

import receptor.core.modules.pin.PinTarget
import kotlin.test.Test
import kotlin.test.assertEquals

class PinRouteTest {
    @Test fun `each page comes back after a rotation`() {
        listOf(PinRoute.Pins, PinRoute.ChooseApp, PinRoute.SetPin("example.pay", "Pay"), PinRoute.SetPin(PinTarget.LOCK_SCREEN, "Lock screen")).forEach {
            assertEquals(it, PinRoute.parse(PinRoute.toSaved(it)))
        }
    }

    @Test fun `a page that can't be read becomes the list`() {
        listOf(listOf("set-pin"), listOf("set-pin", "_bad", "Pay"), listOf("other")).forEach { assertEquals(PinRoute.Pins, PinRoute.parse(it)) }
    }
}
