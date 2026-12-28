package receptor.core.cli

import kotlin.test.Test
import kotlin.test.assertEquals
import receptor.core.android.CallStateInput
import receptor.core.android.SystemBroadcastInput

class SystemCallbackInputTest {
    @Test fun keepsSystemBroadcastActionsAndUnknownActions() {
        val actions = listOf(
            "android.intent.action.ACTION_POWER_CONNECTED" to "power.connected",
            "android.intent.action.ACTION_POWER_DISCONNECTED" to "power.disconnected",
            "android.intent.action.BATTERY_LOW" to "battery.low",
            "android.intent.action.BATTERY_OKAY" to "battery.okay",
            "android.intent.action.SCREEN_ON" to "screen.on",
            "android.intent.action.SCREEN_OFF" to "screen.off",
            "android.intent.action.USER_PRESENT" to "unlocked",
            "android.bluetooth.device.action.ACL_CONNECTED" to "bluetooth.connected",
            "android.bluetooth.device.action.ACL_DISCONNECTED" to "bluetooth.disconnected",
            "unknown" to "ignore", "" to "ignore", null to "ignore",
        )
        for ((action, expected) in actions) assertEquals(expected, broadcast(action))
    }

    @Test fun keepsUnknownCallStatesIdle() {
        for ((state, expected) in listOf(-1 to "idle", 0 to "idle", 1 to "ringing", 2 to "in call", 3 to "idle", Int.MAX_VALUE to "idle")) {
            assertEquals(expected, call(state))
        }
    }

    @Test fun everyOtherCallStateIsIdle() {
        for (state in (-128..128).toList() + listOf(Int.MIN_VALUE, Int.MAX_VALUE) - setOf(1, 2)) assertEquals("idle", call(state), "$state")
    }

    private fun broadcast(action: String?): String = when (val input = SystemBroadcastInput.parse(action)) {
        SystemBroadcastInput.Ignore -> "ignore"
        is SystemBroadcastInput.Event -> input.kind.event.type
    }

    private fun call(state: Int): String = CallStateInput.parse(state, 1, 2).label
}
