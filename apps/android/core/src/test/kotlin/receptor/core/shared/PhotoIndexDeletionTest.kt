package receptor.core.shared

import receptor.core.shared.PhotoIndexDeletion.ALL
import receptor.core.shared.PhotoIndexDeletion.NONE
import receptor.core.shared.PhotoIndexDeletion.SUBJECT
import receptor.core.shared.PhotoIndexDeletion.TEXT
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PhotoIndexDeletionTest {
    @Test fun combiningRequestsNeverDropsPendingWork() {
        for (value in PhotoIndexDeletion.entries) {
            assertEquals(value, value.plus(NONE))
            assertEquals(value, NONE.plus(value))
            assertEquals(value, value.plus(value))
            assertEquals(ALL, value.plus(ALL))
            assertEquals(ALL, ALL.plus(value))
        }
        assertEquals(ALL, SUBJECT.plus(TEXT))
        assertEquals(ALL, TEXT.plus(SUBJECT))
    }

    @Test fun onlyPendingSwitchesAreBlocked() {
        for (value in PhotoIndexDeletion.entries) {
            assertEquals(value != NONE, value.isPending)
            assertEquals(value == ALL || value == SUBJECT, value.blocks(PhotoSearchSwitch.SUBJECT))
            assertEquals(value == ALL || value == TEXT, value.blocks(PhotoSearchSwitch.TEXT))
        }
    }

    @Test fun invalidStoredWorkBlocksBothSwitchesAndLogsOnce() {
        val failures = mutableListOf<String>()
        for ((raw, expected) in listOf(null to NONE, "" to NONE, "subject" to SUBJECT, "text" to TEXT, "all" to ALL)) {
            assertEquals(expected, PhotoIndexDeletion.parse(raw) { failures += it })
            assertEquals(raw.orEmpty(), expected.stored)
        }
        assertTrue(failures.isEmpty())
        assertEquals(ALL, PhotoIndexDeletion.parse("unknown") { failures += it })
        assertEquals(listOf("Invalid stored photo index deletion"), failures)
    }
}
