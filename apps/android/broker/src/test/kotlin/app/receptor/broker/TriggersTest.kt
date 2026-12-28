package app.receptor.broker

import app.receptor.broker.events.Triggers
import app.receptor.broker.ui.toClockText
import receptor.core.events.EventKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class TriggersTest {
    private fun text(id: Int, args: List<Any>): String = StringsXml.getText(id).format(*args.toTypedArray())

    private fun whenInWords(on: String) = Triggers.whenInWords(on, ::text) { toClockText(it, is24Hour = true) }

    @Test fun anUnlockTriggerIsDescribedInWords() {
        assertEquals("when the phone is unlocked", whenInWords(EventKind.UNLOCKED.type))
    }

    @Test fun anEventWithNoWordingIsNamedByItsType() {
        assertEquals("on ${EventKind.BATTERY_OKAY.type}", whenInWords(EventKind.BATTERY_OKAY.type))
    }

    @Test fun aDailyScheduleIsDescribedInWords() {
        assertEquals("every weekday at 07:30", whenInWords("cron:30 7 * * 1-5"))
    }

    @Test fun everyScheduleThatReadInWordsBeforeStillReadsTheSame() {
        val frozen = mapOf(
            "cron:30 7 * * 1-5" to "every weekday at 07:30",
            "cron:0 8 * * *" to "every day at 08:00",
            "cron:5 9 * * 0,6" to "every weekend day at 09:05",
            "cron:5 9 * * 6,0" to "every weekend day at 09:05",
            "cron:0 18 * * 0" to "every Sunday at 18:00",
            "cron:0 18 * * 1" to "every Monday at 18:00",
            "cron:0 18 * * 3" to "every Wednesday at 18:00",
            "cron:0 18 * * 6" to "every Saturday at 18:00",
            "cron:0 18 * * 7" to "every Sunday at 18:00",
            "cron:59 23 * * *" to "every day at 23:59",
        )
        frozen.forEach { (on, words) -> assertEquals(words, whenInWords(on), on) }
    }

    @Test fun aScheduleReadsTheSameInARequestAsOnTheTriggerRow() {
        assertEquals("every weekday at 08:00", whenInWords("cron:0 8 * * mon-fri"))
        assertEquals("every 15 minutes", whenInWords("cron:*/15 * * * *"))
        assertEquals("every hour at :05", whenInWords("cron:5 * * * *"))
        assertEquals("every Tuesday to Thursday at 08:00", whenInWords("cron:0 8 * * tue-thu"))
    }

    @Test fun aScheduleWithNoWordsNeverShowsItsCron() {
        listOf("cron:*/15 9-17 * * 1-5", "cron:0 8 1 * *", "cron:0 8 * * 1,3").forEach { on ->
            assertEquals("on a custom schedule", whenInWords(on), on)
            assertFalse(on.removePrefix("cron:") in whenInWords(on), on)
        }
    }
}
