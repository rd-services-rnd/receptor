package app.receptor.uikit.sheet

import kotlin.test.Test
import kotlin.test.assertEquals

class SheetTapGuardTest {
    @Test fun `confirming dismisses the sheet and then runs the action`() {
        val steps = mutableListOf<String>()
        SheetTapGuard().confirm({ steps += "dismiss" }, { steps += "action" })
        assertEquals(listOf("dismiss", "action"), steps)
    }

    @Test fun `a second tap on confirm does not run the action again`() {
        val steps = mutableListOf<String>()
        val guard = SheetTapGuard()
        guard.confirm({ steps += "dismiss" }, { steps += "action" })
        guard.confirm({ steps += "dismiss" }, { steps += "action" })
        assertEquals(listOf("dismiss", "action"), steps)
    }

    @Test fun `cancelling after confirming does nothing`() {
        val steps = mutableListOf<String>()
        val guard = SheetTapGuard()
        guard.confirm({ steps += "dismiss" }, { steps += "action" })
        guard.cancel { steps += "cancel" }
        assertEquals(listOf("dismiss", "action"), steps)
    }

    @Test fun `confirming after cancelling does not run the action`() {
        val steps = mutableListOf<String>()
        val guard = SheetTapGuard()
        guard.cancel { steps += "cancel" }
        guard.confirm({ steps += "dismiss" }, { steps += "action" })
        assertEquals(listOf("cancel"), steps)
    }

    @Test fun `a second tap on an action that keeps the sheet open does not run it again`() {
        val steps = mutableListOf<String>()
        val guard = SheetTapGuard()
        guard.keepOpenAndRun { steps += "open settings" }
        guard.keepOpenAndRun { steps += "open settings" }
        assertEquals(listOf("open settings"), steps)
    }

    @Test fun `the sheet can still be cancelled after an action that keeps it open`() {
        val steps = mutableListOf<String>()
        val guard = SheetTapGuard()
        guard.keepOpenAndRun { steps += "open settings" }
        guard.cancel { steps += "cancel" }
        assertEquals(listOf("open settings", "cancel"), steps)
    }

    @Test fun `an action that keeps the sheet open does nothing once the sheet is answered`() {
        val steps = mutableListOf<String>()
        val guard = SheetTapGuard()
        guard.cancel { steps += "cancel" }
        guard.keepOpenAndRun { steps += "open settings" }
        assertEquals(listOf("cancel"), steps)
    }

    @Test fun `a fingerprint action that keeps the sheet open asks again after the prompt is closed`() {
        val steps = mutableListOf<String>()
        val guard = SheetTapGuard()
        val turnOn = SheetAction("Turn on", SheetAction.Kind.FINGERPRINT, dismissOnClick = false, isEnabled = true) { steps += "ask" }
        guard.tap(turnOn) { steps += "dismiss" }
        guard.tap(turnOn) { steps += "dismiss" }
        assertEquals(listOf("ask", "ask"), steps)
    }

    @Test fun `a fingerprint action that keeps the sheet open does nothing once the sheet is cancelled`() {
        val steps = mutableListOf<String>()
        val guard = SheetTapGuard()
        val turnOn = SheetAction("Turn on", SheetAction.Kind.FINGERPRINT, dismissOnClick = false, isEnabled = true) { steps += "ask" }
        guard.cancel { steps += "cancel" }
        guard.tap(turnOn) { steps += "dismiss" }
        assertEquals(listOf("cancel"), steps)
    }

    @Test fun `a plain action that keeps the sheet open still runs once until the screen resumes`() {
        val steps = mutableListOf<String>()
        val guard = SheetTapGuard()
        val openSettings = SheetAction("Allow", SheetAction.Kind.PLAIN, dismissOnClick = false, isEnabled = true) { steps += "open settings" }
        guard.tap(openSettings) { steps += "dismiss" }
        guard.tap(openSettings) { steps += "dismiss" }
        assertEquals(listOf("open settings"), steps)
    }
}
