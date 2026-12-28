package receptor.core.cli

import receptor.core.android.BatteryInput
import kotlin.test.Test
import kotlin.test.assertEquals

class BatteryInputTest {
    @Test fun invalidReadingsSkipPluggedChecks() {
        for ((level, scale) in listOf(-1 to 100, 0 to 0, 1 to -1, 101 to 100)) {
            assertEquals<BatteryInput>(BatteryInput.Missing, BatteryInput.parse(level, scale) { error("Unexpected plugged check") })
        }
    }

    @Test fun percentagesUseTheFullScaleWithoutOverflow() {
        assertEquals("100%", parse(Int.MAX_VALUE, Int.MAX_VALUE) { 0 })
        assertEquals("25% charging", parse(50, 200) { 2 })
        assertEquals("33%", parse(1, 3) { 0 })
    }

    @Test fun missingBatteryHasNoChargeMarker() {
        assertEquals("?%", BatteryInput.Missing.description)
    }

    private fun parse(level: Int, scale: Int, readPlugged: () -> Int): String = BatteryInput.parse(level, scale, readPlugged).description
}
