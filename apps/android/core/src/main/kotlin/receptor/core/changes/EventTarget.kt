package receptor.core.changes

import receptor.core.cli.Args
import receptor.core.cli.Opt
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import receptor.core.cli.UsageException
import java.time.ZoneId

sealed interface EventTarget {
    val id: Long

    data class Single(override val id: Long) : EventTarget
    data class Occurrence(override val id: Long, val startMs: Long) : EventTarget
    data class Series(override val id: Long) : EventTarget

    companion object {
        const val OCCURRENCE = "occurrence"
        const val SERIES = "series"
        private const val NOUN = "event"
        private const val FIND_HINT = "Find ids with receptor calendar events."
        private const val OCCURRENCE_HINT = "Use occurrence from receptor calendar events."

        val OPTIONS = listOf(
            Opt(OCCURRENCE, "TIME", "only the event with this occurrence in calendar events"),
            Opt(SERIES, null, "every event in the series, past ones too"),
        )

        fun parse(id: Long, args: Args, phoneZone: ZoneId): EventTarget {
            val occurrence = args.opt(OCCURRENCE)
            if (occurrence == null) return if (args.flag(SERIES)) Series(id) else Single(id)
            if (args.flag(SERIES)) throw UsageException("use --$OCCURRENCE or --$SERIES, not both")
            return Occurrence(id, parseOccurrence(occurrence, phoneZone))
        }

        private fun parseOccurrence(text: String, zone: ZoneId): Long {
            val time = WrittenTime.parse(text, OCCURRENCE, zone)
            return (time as? WrittenTime.Moment)?.ms ?: throw UsageException("--$OCCURRENCE needs the occurrence that calendar events shows")
        }

        fun requireEvent(store: EventStore, target: EventTarget): CalendarEvent {
            val event = store.find(target) ?: throw buildMissing(store, target)
            if (target is Single && event.repeats != null) {
                throw Reasons.fail(Reason.AMBIGUOUS, "That event repeats.", "Use --$OCCURRENCE TIME for one event or --$SERIES for all of them.")
            }
            if (target !is Single) requireRepeating(event, target)
            if (!event.calendar.canChange) throw ChangeCheck.buildUnchangeable("calendar")
            return event
        }

        private fun buildMissing(store: EventStore, target: EventTarget): Exception {
            val other = (target as? Occurrence)?.let { store.find(Single(it.id)) } ?: return ChangeCheck.buildMissing(NOUN, target.id, FIND_HINT)
            requireRepeating(other, target)
            return Reasons.fail(Reason.NOT_FOUND, "That series has no event at that time.", OCCURRENCE_HINT)
        }

        private fun requireRepeating(event: CalendarEvent, target: EventTarget) {
            if (event.repeats != null) return
            val option = if (target is Series) SERIES else OCCURRENCE
            throw Reasons.fail(Reason.FAILED, "That event doesn't repeat. Nothing was done.", "Leave out --$option.")
        }
    }
}
