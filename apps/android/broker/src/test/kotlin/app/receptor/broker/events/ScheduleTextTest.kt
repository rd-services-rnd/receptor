package app.receptor.broker.events

import app.receptor.broker.StringsXml
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import receptor.core.events.CronShape

class ScheduleTextTest {
    private fun text(cron: String): String =
        toScheduleText(CronShape.toShape(cron), { id, args -> StringsXml.getText(id).format(*args.toTypedArray()) }, LocalTime::toString)

    @Test fun `a step that divides the hour reads as a repeat`() {
        assertEquals("Every 15 minutes", text("*/15 * * * *"))
    }

    @Test fun `a step that doesn't divide the hour names the minutes past each hour`() {
        assertEquals("At :00 and :40 each hour", text("*/40 * * * *"))
        assertEquals("At :00, :25 and :50 each hour", text("*/25 * * * *"))
    }

    @Test fun `a fixed minute reads as every hour at that minute`() {
        assertEquals("Every hour at :05", text("5 * * * *"))
    }
}
