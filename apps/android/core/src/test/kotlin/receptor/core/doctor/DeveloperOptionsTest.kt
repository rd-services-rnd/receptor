package receptor.core.doctor

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DeveloperOptionsTest {
    @Test fun onlySettingValueOneMeansDeveloperOptionsAreEnabled() {
        assertTrue(DeveloperOptions.isEnabled(1))
        assertFalse(DeveloperOptions.isEnabled(0))
        assertFalse(DeveloperOptions.isEnabled(-1))
        assertFalse(DeveloperOptions.isEnabled(2))
    }

    @Test fun launchesDeveloperOptionsWithDeviceInfoFallbackWhenEnabled() {
        assertEquals(
            listOf(
                DeveloperOptions.ACTION_APPLICATION_DEVELOPMENT_SETTINGS,
                DeveloperOptions.ACTION_DEVICE_INFO_SETTINGS,
            ),
            DeveloperOptions.toIntentActions(isEnabled = true),
        )
    }

    @Test fun launchesDeviceInfoDirectlyWhenDeveloperOptionsAreDisabled() {
        assertEquals(
            listOf(DeveloperOptions.ACTION_DEVICE_INFO_SETTINGS),
            DeveloperOptions.toIntentActions(isEnabled = false),
        )
    }
}
