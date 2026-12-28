package app.receptor.module.screen

import android.content.Intent
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ScreenSettingsActivityTest {
    @Test fun approvalOnlyPromptsForAnUnsavedSelection() {
        assertTrue(shouldShowPicker(Intent.ACTION_MAIN, null))
        assertFalse(shouldShowPicker(Intent.ACTION_MAIN, emptySet()))
        assertFalse(shouldShowPicker(Intent.ACTION_MAIN, setOf("example.app")))
    }

    @Test fun moreSettingsAlwaysOpensThePicker() {
        assertTrue(shouldShowPicker(null, null))
        assertTrue(shouldShowPicker(null, emptySet()))
        assertTrue(shouldShowPicker(null, setOf("example.app")))
    }
}
