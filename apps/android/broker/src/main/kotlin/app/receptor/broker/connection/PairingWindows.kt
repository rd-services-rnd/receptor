package app.receptor.broker.connection

import receptor.core.Clock
import receptor.core.auth.PairingWindow
import receptor.core.connect.ConnectStep

internal class PairingWindows(clock: Clock) {
    val everyDirectRoute = PairingWindow(clock)
    val webAddress = PairingWindow(clock)
    val thisPhone = PairingWindow(clock)

    fun listFor(step: ConnectStep): List<PairingWindow> = when {
        !step.shouldHoldPairingWindow -> emptyList()
        step == ConnectStep.LocalAddress -> listOf(thisPhone)
        step == ConnectStep.WebAddress -> listOf(everyDirectRoute, webAddress)
        else -> listOf(everyDirectRoute)
    }
}
