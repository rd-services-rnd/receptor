package app.receptor.broker

import app.receptor.broker.health.HealthConnectGuard
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HealthConnectGuardTest {
    @Test fun switchWidgetsCountAsAccessSwitches() {
        listOf("android.widget.Switch", "androidx.appcompat.widget.SwitchCompat", "com.google.android.material.materialswitch.MaterialSwitch")
            .forEach { assertTrue(HealthConnectGuard.isAccessSwitchClass(it), it) }
    }

    @Test fun checkedDataControlsAreNotAccessSwitches() {
        listOf("android.widget.CheckBox", "android.widget.CheckedTextView", "android.widget.RadioButton", "android.widget.ToggleButton", "")
            .forEach { assertFalse(HealthConnectGuard.isAccessSwitchClass(it), it) }
    }
}
