package app.receptor.module.pin

import androidx.compose.runtime.saveable.Saver
import receptor.core.modules.pin.PinTarget

internal sealed interface PinRoute {
    data object Pins : PinRoute
    data object ChooseApp : PinRoute
    data class SetPin(val target: String, val name: String) : PinRoute

    companion object {
        private const val CHOOSE_APP = "choose-app"
        private const val SET_PIN = "set-pin"

        val saver = Saver<PinRoute, ArrayList<String>>(save = { toSaved(it) }, restore = ::parse)

        fun toSaved(route: PinRoute): ArrayList<String> = when (route) {
            Pins -> arrayListOf()
            ChooseApp -> arrayListOf(CHOOSE_APP)
            is SetPin -> arrayListOf(SET_PIN, route.target, route.name)
        }

        fun parse(saved: List<String>): PinRoute = when (saved.firstOrNull()) {
            CHOOSE_APP -> ChooseApp
            SET_PIN -> if (saved.size == 3 && PinTarget.isValid(saved[1])) SetPin(saved[1], saved[2]) else Pins
            else -> Pins
        }
    }
}
