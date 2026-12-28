package receptor.core.modules.pin

import kotlinx.serialization.Serializable
import receptor.core.modules.screen.Field

sealed interface PinReply {
    @Serializable
    class Place(val field: Field, val keys: List<Int>, val label: String, val ask: Boolean, val place: String) : PinReply {
        init {
            require(keys.isEmpty() || keys.size == PinLimits.digits.count())
            require(keys.all { it > 0 } && keys.distinct().size == keys.size)
            require(PinLimits.isLabelValid(label))
            PinLimits.requirePlace(place)
        }
    }

    @Serializable
    data object Empty : PinReply

    @Serializable
    class Listed(val pins: List<Entry>) : PinReply {
        init {
            require(pins.size <= PinLimits.MAX_SAVED_PINS)
            require(pins.map(Entry::target).toSet().size == pins.size)
        }

        @Serializable
        class Entry(val target: String, val ask: Boolean) {
            init { require(PinTarget.isValid(target)) }
        }
    }
}
