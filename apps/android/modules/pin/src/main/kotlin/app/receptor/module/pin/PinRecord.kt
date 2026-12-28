package app.receptor.module.pin

import kotlinx.serialization.Serializable
import receptor.core.modules.pin.PinLimits
import receptor.core.modules.pin.PinTarget

@Serializable
internal class PinRecord(val label: String, val sealed: String, val ask: Boolean = true) {
    init { require(PinLimits.isLabelValid(label) && sealed.isNotBlank()) }

    fun shouldAsk(target: String): Boolean = PinTarget.isApp(target) && ask
}
