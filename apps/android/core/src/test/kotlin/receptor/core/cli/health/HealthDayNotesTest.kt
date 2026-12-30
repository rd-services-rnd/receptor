package receptor.core.cli.health

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HealthDayNotesTest {
    private val today = LocalDate.of(2026, 11, 10)

    private fun daysAgo(vararg known: Pair<Int, Boolean>) = known.associate { (ago, hasData) -> today.minusDays(ago.toLong()) to hasData }

    @Test fun `three complete days are enough and need no note`() {
        assertEquals(emptyList(), HealthDayNotes.list(daysAgo(3 to true, 2 to true, 1 to true), today))
    }

    @Test fun `an average needs three days that are over and have a record`() {
        assertTrue(HealthDayNotes.hasEnough(daysAgo(3 to true, 2 to true, 1 to true), today))
        assertFalse(HealthDayNotes.hasEnough(daysAgo(2 to true, 1 to true, 0 to true), today))
        assertFalse(HealthDayNotes.hasEnough(daysAgo(3 to true, 2 to false, 1 to true), today))
        assertFalse(HealthDayNotes.hasEnough(emptyMap(), today))
    }

    @Test fun `no record at all is never taken for zero`() {
        assertEquals(
            listOf("Note: Health Connect has no record for these days. That isn't zero, so say there's nothing to go on yet."),
            HealthDayNotes.list(emptyMap(), today),
        )
    }

    @Test fun `today and days with no record never count towards an average`() {
        val days = daysAgo(3 to true, 2 to false, 1 to true, 0 to true)
        assertEquals(2, HealthDayNotes.countComplete(days, today))
        assertEquals(
            listOf(
                "Note: today isn't over, so leave it out of an average.",
                "Note: a day with no value has no record. That isn't zero, so leave it out of an average.",
                "Note: fewer than 3 complete days, so there isn't enough yet for an average.",
            ),
            HealthDayNotes.list(days, today),
        )
    }
}
