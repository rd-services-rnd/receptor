package app.receptor.module.pin

import receptor.core.modules.pin.PinCall
import kotlin.test.Test
import kotlin.test.assertEquals

class PinCallTurnTest {
    private val turn = PinCallTurn()

    private fun runDuring(first: PinCall<*, *>, second: PinCall<*, *>): String =
        turn.runUnlessBusy(first, onBusy = { "first refused" }) {
            turn.runUnlessBusy(second, onBusy = { "refused" }) { "ran" }
        }

    @Test fun twoPartsOfAPageCanListThePinsAtOnce() {
        assertEquals("ran", runDuring(PinCall.LIST_PINS, PinCall.LIST_PINS))
    }

    @Test fun listingThePinsNeitherWaitsForNorBlocksTyping() {
        assertEquals("ran", runDuring(PinCall.TYPE_PIN, PinCall.LIST_PINS))
        assertEquals("ran", runDuring(PinCall.LIST_PINS, PinCall.TYPE_PIN))
    }

    @Test fun aSecondCallThatUsesAPinIsRefusedUntilTheFirstEnds() {
        assertEquals("refused", runDuring(PinCall.TYPE_PIN, PinCall.FIND_PIN_PLACE))
        assertEquals("ran", turn.runUnlessBusy(PinCall.FIND_PIN_PLACE, onBusy = { "refused" }) { "ran" })
    }
}
