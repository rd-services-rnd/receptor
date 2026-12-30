package app.receptor.broker.ui.screens

import app.receptor.broker.ui.screens.connect.isNotificationPageDue
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TurnOnNotificationsTest {
    @Test fun `notifications are explained once, before the owner's app is opened`() {
        assertTrue(isNotificationPageDue(isOn = false, wasAnswered = false, hasQuestion = true))
        assertFalse(isNotificationPageDue(isOn = false, wasAnswered = true, hasQuestion = true))
    }

    @Test fun `a phone with notifications on skips the page`() {
        assertFalse(isNotificationPageDue(isOn = true, wasAnswered = false, hasQuestion = true))
    }

    @Test fun `connecting another agent later doesn't show the page`() {
        assertFalse(isNotificationPageDue(isOn = false, wasAnswered = false, hasQuestion = false))
    }
}
