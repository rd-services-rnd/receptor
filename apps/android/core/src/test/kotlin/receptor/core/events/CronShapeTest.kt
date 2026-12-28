package receptor.core.events

import java.time.DayOfWeek
import kotlin.test.Test
import kotlin.test.assertEquals

class CronShapeTest {
    @Test fun `a step over minutes repeats every so many minutes`() {
        assertEquals(CronShape.EveryMinutes(15), CronShape.toShape("*/15 * * * *"))
    }

    @Test fun `a step that doesn't divide the hour lists the minutes it runs at, because cron starts again each hour`() {
        assertEquals(CronShape.AtMinutes(listOf(0, 40)), CronShape.toShape("*/40 * * * *"))
        assertEquals(CronShape.AtMinutes(listOf(0, 25, 50)), CronShape.toShape("*/25 * * * *"))
        assertEquals(CronShape.AtMinutes(listOf(0, 7, 14, 21, 28, 35, 42, 49, 56)), CronShape.toShape("*/7 * * * *"))
    }

    @Test fun `every step from 1 to 59 reads as a repeat only when it divides the hour`() {
        for (step in 1..59) {
            val expected = if (60 % step == 0) CronShape.EveryMinutes(step) else CronShape.AtMinutes((0 until 60 step step).toList())
            assertEquals(expected, CronShape.toShape("*/$step * * * *"), "*/$step")
        }
    }

    @Test fun `a fixed minute with any hour repeats every hour`() {
        assertEquals(CronShape.Hourly(5), CronShape.toShape("5 * * * *"))
    }

    @Test fun `a fixed time reads its days by number or by name`() {
        assertEquals(CronShape.AtTime(CronDays.Every, 7, 30), CronShape.toShape("30 7 * * *"))
        assertEquals(CronShape.AtTime(CronDays.Weekdays, 8, 0), CronShape.toShape("0 8 * * 1-5"))
        assertEquals(CronShape.AtTime(CronDays.Weekdays, 8, 0), CronShape.toShape("0 8 * * Mon-Fri"))
        assertEquals(CronShape.AtTime(CronDays.Weekends, 8, 0), CronShape.toShape("0 8 * * 6,0"))
        assertEquals(CronShape.AtTime(CronDays.One(DayOfWeek.SUNDAY), 8, 0), CronShape.toShape("0 8 * * 7"))
        assertEquals(CronShape.AtTime(CronDays.Range(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY), 8, 0), CronShape.toShape("0 8 * * 2-4"))
    }

    @Test fun `anything words can't say plainly is custom`() {
        listOf(
            "*/15 9-17 * * 1-5", "0 8 1 * *", "0 8 * 6 *", "0 8 * * 1,3", "0 8 * * 1-5/2", "0 */2 * * *",
            "60 8 * * *", "0 24 * * *", "0 8 * * 8", "0 8 * * 5-2", "*/0 * * * *", "*/x * * * *", "0 8 * *", "",
        ).forEach { assertEquals(CronShape.Custom, CronShape.toShape(it), it) }
    }
}
