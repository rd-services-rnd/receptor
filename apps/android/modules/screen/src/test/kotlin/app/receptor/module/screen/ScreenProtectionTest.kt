package app.receptor.module.screen

import receptor.core.modules.screen.ScreenReply.SetupStatus
import receptor.core.modules.screen.ScreenReply.SetupStatus.AvoidList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ScreenProtectionTest {
    @Test fun `an empty list counts as saved and a missing one does not`() {
        assertEquals(SetupStatus(1, AvoidList.SAVED), toSetupStatus(Result.success(emptySet())))
        assertEquals(SetupStatus(1, AvoidList.SAVED), toSetupStatus(Result.success(setOf("example.app"))))
        assertEquals(SetupStatus(1, AvoidList.NOT_SAVED), toSetupStatus(Result.success(null)))
        assertEquals(SetupStatus(1, AvoidList.UNREADABLE), toSetupStatus(Result.failure(ClassCastException())))
    }

    @Test fun `a list that did not reach storage is taken back`() {
        for (previous in listOf(null, setOf("example.old"))) {
            var held: Set<String>? = previous
            assertFalse(saveOrRestore(previous, setOf("example.new")) { held = it; false })
            assertEquals(previous, held)
        }
    }

    @Test fun `a saved list is written once`() {
        val writes = mutableListOf<Set<String>?>()
        assertTrue(saveOrRestore(null, emptySet()) { writes.add(it) })
        assertEquals(listOf<Set<String>?>(emptySet()), writes)
    }
}
