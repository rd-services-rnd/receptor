package app.receptor.broker.ui.screens

import app.receptor.broker.R
import app.receptor.broker.StringsXml
import app.receptor.broker.events.Triggers
import app.receptor.broker.ui.toClockText
import receptor.core.events.EventKind
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import app.receptor.broker.ui.screens.agent.TriggerRule
import app.receptor.broker.ui.screens.agent.listTriggerRules
import app.receptor.broker.ui.screens.agent.triggerRuns
import app.receptor.broker.ui.screens.agent.triggerWhen

class TriggerWordsTest {
    private fun text(id: Int, args: List<Any>): String = StringsXml.getText(id).format(*args.toTypedArray())

    private fun clock24(time: LocalTime) = toClockText(time, is24Hour = true)

    private fun trigger(on: String, cron: String? = null, filter: List<String> = emptyList()) = Triggers.Trigger(
        id = "t1", name = "Parcels", on = on, filter = filter, cron = cron, nextAt = null, action = "run",
        target = "echo hi", secret = null, timeoutS = 600, connectionId = "c1", created = 0L, lastRun = null, runs = 0, isOwnerApproved = false,
    )

    @Test fun `every event a trigger can wait for reads in words`() {
        val unnamed = StringsXml.getText(R.string.connections_event_other)
        EventKind.entries.forEach { kind ->
            assertNotEquals(unnamed, triggerWhen(trigger(kind.type), ::text, ::clock24), kind.type)
        }
        assertEquals("When the phone is unlocked", triggerWhen(trigger(EventKind.UNLOCKED.type), ::text, ::clock24))
    }

    @Test fun `a schedule with no words reads as custom and keeps the exact rule for the details`() {
        val custom = trigger("cron", cron = "*/15 9-17 * * 1-5")
        assertEquals("On a custom schedule", triggerWhen(custom, ::text, ::clock24))
        assertEquals(listOf(TriggerRule(R.string.connections_trigger_schedule, "*/15 9-17 * * 1-5")), listTriggerRules(custom, ::text))
    }

    @Test fun `a schedule in words needs no exact rule`() {
        val daily = trigger("cron", cron = "30 7 * * 1-5")
        assertEquals("Every weekday at 07:30", triggerWhen(daily, ::text, ::clock24))
        assertEquals(emptyList(), listTriggerRules(daily, ::text))
    }

    @Test fun `a schedule's time follows the phone's clock setting`() {
        val daily = trigger("cron", cron = "30 19 * * 1-5")
        assertEquals("Every weekday at 19:30", triggerWhen(daily, ::text, ::clock24))
        assertEquals("Every weekday at 7:30 PM", triggerWhen(daily, ::text) { time -> toClockText(time, is24Hour = false).uppercase() })
        assertEquals("Every Tuesday at [08:00]", triggerWhen(trigger("cron", cron = "0 8 * * tue"), ::text) { "[$it]" })
    }

    @Test fun `every schedule the trigger rows put in words before still reads the same`() {
        val frozen = mapOf(
            "*/15 * * * *" to "Every 15 minutes",
            "*/5 * * * *" to "Every 5 minutes",
            "5 * * * *" to "Every hour at :05",
            "45 * * * *" to "Every hour at :45",
            "30 7 * * *" to "Every day at 07:30",
            "0 0 * * *" to "Every day at 00:00",
            "30 7 * * 3" to "Every Wednesday at 07:30",
            "0 0 * * 0" to "Every Sunday at 00:00",
            "0 0 * * 7" to "Every Sunday at 00:00",
            "15 18 * * 5" to "Every Friday at 18:15",
            "30 7 * * 1-5" to "Every weekday at 07:30",
        )
        frozen.forEach { (cron, words) ->
            assertEquals(words, triggerWhen(trigger("cron", cron = cron), ::text, ::clock24), cron)
            assertEquals(emptyList(), listTriggerRules(trigger("cron", cron = cron), ::text), cron)
        }
    }

    @Test fun `day names and day ranges read in words`() {
        val words = mapOf(
            "0 8 * * mon-fri" to "Every weekday at 08:00",
            "0 8 * * MON-FRI" to "Every weekday at 08:00",
            "0 8 * * 1,2,3,4,5" to "Every weekday at 08:00",
            "0 8 * * sat,sun" to "Every weekend day at 08:00",
            "0 8 * * 6-7" to "Every weekend day at 08:00",
            "0 8 * * tue" to "Every Tuesday at 08:00",
            "0 8 * * 2-4" to "Every Tuesday to Thursday at 08:00",
            "0 8 * * 5-7" to "Every Friday to Sunday at 08:00",
            "0 8 * * 0-6" to "Every day at 08:00",
        )
        words.forEach { (cron, expected) ->
            assertEquals(expected, triggerWhen(trigger("cron", cron = cron), ::text, ::clock24), cron)
            assertEquals(emptyList(), listTriggerRules(trigger("cron", cron = cron), ::text), cron)
        }
    }

    @Test fun `conditions read in words and keep the exact conditions for the details`() {
        val filtered = trigger(EventKind.SMS_RECEIVED.type, filter = listOf("text~parcel", "from=Bob"))
        assertEquals("When a text arrives, if its conditions match", triggerWhen(filtered, ::text, ::clock24))
        assertEquals(listOf(TriggerRule(R.string.connections_trigger_conditions, "text~parcel\nfrom=Bob")), listTriggerRules(filtered, ::text))
    }

    @Test fun `an event Receptor doesn't know never shows its type in the words`() {
        val unknown = trigger("door.opened")
        assertEquals("When something happens on this phone", triggerWhen(unknown, ::text, ::clock24))
        assertEquals(listOf(TriggerRule(R.string.connections_trigger_event, "door.opened")), listTriggerRules(unknown, ::text))
    }

    @Test fun `a trigger's runs read the same on its row and in its sheet`() {
        val fresh = trigger(EventKind.UNLOCKED.type)
        assertEquals("hasn't run yet", triggerRuns(fresh, ::text))
        assertEquals("1 run", triggerRuns(fresh.copy(lastRun = 5L, runs = 1), ::text))
        assertEquals("3 runs", triggerRuns(fresh.copy(lastRun = 5L, runs = 3), ::text))
        assertEquals(
            "When the phone is unlocked, runs a script · made 10 Dec · hasn't run yet",
            text(R.string.connections_trigger_line, listOf("When the phone is unlocked", "runs a script", "10 Dec", triggerRuns(fresh, ::text))),
        )
        assertEquals("Made 10 Dec · hasn't run yet", text(R.string.connections_trigger_made, listOf("10 Dec", triggerRuns(fresh, ::text))))
    }

    @Test fun `the triggers section says what triggers do, without syntax`() {
        assertEquals(
            "Triggers can automatically send data to websites or run code.",
            StringsXml.getText(R.string.connections_triggers_line),
        )
    }
}
