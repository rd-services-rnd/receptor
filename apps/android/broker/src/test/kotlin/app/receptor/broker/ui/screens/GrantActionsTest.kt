package app.receptor.broker.ui.screens

import android.Manifest
import android.provider.Settings
import receptor.core.abilities.AskablePermissions
import kotlin.test.Test
import kotlin.test.assertEquals

class GrantActionsTest {
    @Test fun `notification permission constant matches Android Manifest constant`() {
        assertEquals(Manifest.permission.POST_NOTIFICATIONS, AskablePermissions.POST_NOTIFICATIONS)
    }

    @Test fun `accessibility step opens standard accessibility settings without privileged details intent`() {
        assertEquals(listOf(Settings.ACTION_ACCESSIBILITY_SETTINGS), listAccessibilityActions())
    }
}
