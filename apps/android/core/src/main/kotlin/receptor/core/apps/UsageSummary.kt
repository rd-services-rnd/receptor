package receptor.core.apps

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.Exit
import receptor.core.cli.ArgumentParser
import receptor.core.cli.Call
import receptor.core.cli.Command
import receptor.core.cli.Description
import receptor.core.cli.SinceInput
import receptor.core.cli.Tier
import receptor.core.items.buildItem
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

interface UsageRecord {
    fun requireAccess()
    fun listEvents(fromMs: Long, untilMs: Long): List<UsageEvent>
    fun toAppKind(packageName: String): UsageAppKind
    fun toAppName(packageName: String): String
}

class UsageSummary(private val openRecord: () -> UsageRecord, private val getZone: () -> ZoneId) : Command() {
    override val name = "usage summary"
    override val summary = "One row per day: time in apps, unlocks, quick checks, busiest hours and apps opened first (default: last 7 days)"
    override val tier = Tier.READ
    override val listing = true
    override val arguments = ArgumentParser(SinceInput::parse)
    override val details = HOW_IT_COUNTS

    override fun describe(call: Call) = Description("Read a summary of app use", done = "Read a summary of app use")

    override suspend fun run(call: Call): Int {
        val record = openRecord()
        record.requireAccess()
        val zone = getZone()
        val nowMs = call.io.clock.now()
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val sinceMs = call.arguments(arguments).getOrThrow()
            .toEpochMillis({ today.minusDays(DAYS_BEFORE_TODAY).atStartOfDay(zone).toInstant().toEpochMilli() }, { nowMs }) { zone }
        val first = Instant.ofEpochMilli(sinceMs).atZone(zone).toLocalDate()
        val events = record.listEvents(first.minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(), nowMs)
        val days = UsageDays(zone, record::toAppKind).build(events, first, nowMs)
        call.emitList(days.map { toRow(it, record) }, empty = "(no app use recorded since $first)")
        days.firstOrNull()?.let { call.err(toNote(first, it.date)) }
        return Exit.OK
    }

    private fun toRow(day: UsageDay, record: UsageRecord): JsonObject = buildItem(
        "day" to JsonPrimitive(day.date.toString()),
        "complete" to JsonPrimitive(day.isComplete),
        "minutes" to toMinutes(day.appMs),
        "unlocks" to day.unlocks?.let(::JsonPrimitive),
        "quick_checks" to day.quickChecks?.let(::JsonPrimitive),
        "busiest_hours" to JsonArray(day.busiestHours.map { buildItem("hour" to JsonPrimitive("%02d:00".format(it.hour)), "minutes" to toMinutes(it.appMs)) }),
        "opened_first" to JsonArray(day.openedFirst.map { buildItem("app" to JsonPrimitive(record.toAppName(it.packageName)), "times" to JsonPrimitive(it.times)) }),
    )

    private fun toMinutes(ms: Long) = JsonPrimitive(ms / UsageDays.MINUTE_MS)

    private fun toNote(asked: LocalDate, known: LocalDate): String =
        "Note: $HOW_IT_COUNTS" + if (known > asked) " Android has no record before $known." else ""

    private companion object {
        const val DAYS_BEFORE_TODAY = 6L
        const val HOW_IT_COUNTS = "Days are local, midnight to midnight. minutes is time with an app in front. A quick check is an unlock where the screen " +
            "went off or locked within a minute. opened_first is the first app after an unlock, and how many times. The home screen and hidden apps " +
            "aren't counted. complete is false for today, and for a day Android kept only part of."
    }
}
