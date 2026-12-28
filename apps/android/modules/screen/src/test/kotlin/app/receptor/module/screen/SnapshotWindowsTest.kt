package app.receptor.module.screen

import receptor.core.modules.screen.ScreenRefusal
import receptor.core.modules.screen.ScreenRequest
import receptor.core.modules.screen.Window
import receptor.core.modules.screen.WindowType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class SnapshotWindowsTest {
    private val app = Window(1, WindowType.APPLICATION, "example.app", true, emptyList(), emptyList())
    private val ime = Window(2, WindowType.INPUT_METHOD, "example.ime", false, emptyList(), emptyList())
    private val other = Window(3, WindowType.APPLICATION, ime.packageName, false, emptyList(), emptyList())
    private val overlay = Window(4, WindowType.ACCESSIBILITY_OVERLAY, "example.overlay", false, emptyList(), emptyList())
    private val facts = listOf(app, ime, other, overlay)

    @Test fun onlyTheOptedInInputMethodWindowCanSupplyNodes() {
        val normal = SnapshotWindows(ScreenRequest.Snapshot("example.app"), app.id, facts)
        val withKeyboard = SnapshotWindows(ScreenRequest.Snapshot("example.app", keyboard = true), app.id, facts)
        assertEquals(app.packageName, normal.findPackage(app.id))
        assertEquals(app.packageName, withKeyboard.findPackage(app.id))
        assertNull(normal.findPackage(ime.id))
        assertEquals(ime.packageName, withKeyboard.findPackage(ime.id))
        assertNull(withKeyboard.findPackage(other.id))
        assertNull(withKeyboard.findPackage(overlay.id))
    }

    @Test fun aKeyboardTargetRequiresPressAndTheSameCurrentInputMethodWindow() {
        val captured = SnapshotWindows(ScreenRequest.Snapshot("example.app", keyboard = true), app.id, facts)
        assertEquals(ime.packageName, captured.requireTargetPackage(ime.id, allowKeyboard = true) { ime.packageName })
        for (current in listOf(null, "example.replacement")) {
            val failure = assertFailsWith<ModuleCallFailure> {
                captured.requireTargetPackage(ime.id, allowKeyboard = true) { current }
            }
            assertEquals(ScreenRefusal.MOVED, failure.reason)
        }
        assertFailsWith<ModuleCallFailure> {
            captured.requireTargetPackage(ime.id, allowKeyboard = false) { ime.packageName }
        }
    }

    @Test fun aKeyboardTargetExpiresWhenTheAdmittedFrontChanges() {
        val captured = SnapshotWindows(ScreenRequest.Snapshot("example.app", keyboard = true), app.id, facts)
        captured.requireFront("example.app", app.id)
        for ((pkg, id) in listOf("example.other" to app.id, "example.app" to other.id)) {
            val failure = assertFailsWith<ModuleCallFailure> { captured.requireFront(pkg, id) }
            assertEquals(ScreenRefusal.MOVED, failure.reason)
        }
    }
}
