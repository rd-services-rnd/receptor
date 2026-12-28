package receptor.core.modules.pin

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import receptor.core.modules.ModulePackageName
import receptor.core.modules.screen.Node
import receptor.core.modules.screen.Window
import receptor.core.modules.screen.requireSnapshotFacts

sealed interface PinRequest {
    @Serializable
    class FindPlace(
        @SerialName("package") val packageName: String,
        val nodes: List<Node>,
        val windows: List<Window>,
    ) : PinRequest {
        init {
            require(packageName != PinTarget.LOCK_SCREEN && ModulePackageName.isValid(packageName))
            requireSnapshotFacts(packageName, keyboard = true, nodes, windows)
        }
    }

    @Serializable
    data object ListPins : PinRequest

    @Serializable
    class Forget(val target: String) : PinRequest {
        init { require(PinTarget.isValid(target)) }
    }

    @Serializable
    class Release(val place: String) : PinRequest {
        init { PinLimits.requirePlace(place) }
    }
}
