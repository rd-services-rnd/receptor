package app.receptor.broker.ui.screens

import android.provider.Settings
import receptor.core.doctor.DeveloperOptions
import kotlin.test.Test
import kotlin.test.assertEquals

class DiagnosticsScreenTest {
    @Test fun `developer options action constants match Android Settings`() {
        assertEquals(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS, DeveloperOptions.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
        assertEquals(Settings.ACTION_DEVICE_INFO_SETTINGS, DeveloperOptions.ACTION_DEVICE_INFO_SETTINGS)
    }
}
