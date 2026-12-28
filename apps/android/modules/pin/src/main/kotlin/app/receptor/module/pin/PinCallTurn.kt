package app.receptor.module.pin

import receptor.core.modules.pin.PinCall
import java.util.concurrent.atomic.AtomicBoolean

internal class PinCallTurn {
    private val busy = AtomicBoolean()

    fun <T> runUnlessBusy(call: PinCall<*, *>, onBusy: () -> T, run: () -> T): T {
        if (call == PinCall.LIST_PINS) return run()
        if (!busy.compareAndSet(false, true)) return onBusy()
        try {
            return run()
        } finally {
            busy.set(false)
        }
    }
}
