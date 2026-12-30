package app.receptor.broker.health

import app.receptor.broker.BrokerApp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.request.AggregateGroupByPeriodRequest
import androidx.health.connect.client.time.TimeRangeFilter
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.Exit
import receptor.core.cli.ArgumentParser
import receptor.core.cli.Call
import receptor.core.cli.Command
import receptor.core.cli.Opt
import receptor.core.cli.Tier
import receptor.core.cli.health.HealthDailyInput
import receptor.core.cli.health.HealthDayNotes
import receptor.core.cli.health.HealthDays
import java.time.LocalDate
import java.time.Period
import java.time.ZoneId
import kotlin.reflect.KClass

class HealthDaily(private val app: BrokerApp) : Command() {
    override val arguments = ArgumentParser { args, record -> HealthDailyInput.parse(args, dailyHealthMeasures.keys, record) }
    override fun describe(call: Call) = receptor.core.cli.Description("Read daily health totals",
        done = "Read daily " + HealthRecordTypes.toNoun(call.arguments(arguments).name) + " totals from Health Connect")
    override val name = "health daily"
    override val usage = "<type>"
    override val summary = "One row per day: totals or averages, with overlap between apps removed (default: last 7 days)"
    override val tier = Tier.READ
    override val options = listOf(
        Opt("since", "DATE", "first day (2026-11-01, 7d); default 7 days ago"),
        Opt("until", "DATE", "last day, inclusive (default today)"),
        Opt("out", "PATH", "write the results to this file"),
    )
    override val details = "Types: ${dailyHealthMeasures.keys.joinToString(", ")}. Days are local (the phone's time zone). " +
        "Sleep is split at midnight, so a night counts towards both days."

    override suspend fun run(call: Call): Int {
        val input = call.arguments(arguments)
        val name = input.type.getOrThrow().name
        val measure = dailyHealthMeasures.getValue(name)
        val client = healthClient(app)
        HealthAccess.open(app, client).requireRead(name, HealthRecordTypes.all.getValue(name))
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val range = input.toRange(today, zone, System::currentTimeMillis, ZoneId::systemDefault)
        val rows = DailyHealth(client, zone).listRows(measure, range.first, range.last)
        call.emitList(rows.map { it.json }, empty = "(no $name between ${range.first} and ${range.last})")
        HealthDayNotes.list(rows.associate { it.date to it.hasData }, today).forEach { call.err(it) }
        return Exit.OK
    }
}

internal class DailyHealth(private val client: HealthConnectClient, private val zone: ZoneId) {
    class Row(val date: LocalDate, val hasData: Boolean, val json: JsonObject)

    suspend fun listRows(measure: DailyHealthMeasure, first: LocalDate, last: LocalDate): List<Row> {
        val rows = when (measure) {
            is DailyHealthMeasure.Totals -> listTotals(measure, first, last)
            is DailyHealthMeasure.Average<*> -> listAverages(measure, first, last)
            is DailyHealthMeasure.Workouts -> listWorkouts(measure, first, last)
        }
        return if (rows.any { it.hasData }) rows else emptyList()
    }

    private suspend fun listTotals(measure: DailyHealthMeasure.Totals, first: LocalDate, last: LocalDate): List<Row> {
        val request = AggregateGroupByPeriodRequest(
            metrics = measure.fields.map { it.metric }.toSet(),
            timeRangeFilter = TimeRangeFilter.between(first.atStartOfDay(), last.plusDays(1).atStartOfDay()),
            timeRangeSlicer = Period.ofDays(1),
        )
        return client.aggregateGroupByPeriod(request).map { bucket ->
            val values = measure.fields.map { field -> field.key to bucket.result[field.metric]?.let(field.toNumber) }
            buildRow(bucket.startTime.toLocalDate(), measure, bucket.result.dataOrigins.map { it.packageName }.sorted(), values.any { it.second != null }) {
                values.forEach { (key, value) -> putRounded(key, value) }
            }
        }
    }

    private suspend fun <T : Record> listAverages(measure: DailyHealthMeasure.Average<T>, first: LocalDate, last: LocalDate): List<Row> {
        val readings = listRecords(measure.type, first, last).map(measure.toReading)
        return HealthDays(zone).toAverages(readings, first, last).map { (date, day) ->
            buildRow(date, measure, day?.sources.orEmpty(), day != null) { putRounded(VALUE, day?.value) }
        }
    }

    private suspend fun listWorkouts(measure: DailyHealthMeasure.Workouts, first: LocalDate, last: LocalDate): List<Row> {
        val sessions = listRecords(measure.type, first, last).map(measure.toSession)
        return HealthDays(zone).toWorkouts(sessions, first, last).map { (date, day) ->
            buildRow(date, measure, day?.sources.orEmpty(), day != null) {
                putRounded(VALUE, day?.minutes)
                put("count", day?.count)
            }
        }
    }

    private suspend fun <T : Record> listRecords(type: KClass<T>, first: LocalDate, last: LocalDate): List<T> =
        client.listRecords(type, TimeRangeFilter.between(first.atStartOfDay(), last.plusDays(1).atStartOfDay()), Int.MAX_VALUE)

    private fun buildRow(date: LocalDate, measure: DailyHealthMeasure, sources: List<String>, hasData: Boolean, putValues: JsonObjectBuilder.() -> Unit) =
        Row(date, hasData, buildJsonObject {
            put("date", date.toString())
            putValues()
            put("unit", measure.unit)
            measure.meaning?.let { put("measure", it) }
            put("sources", JsonArray(sources.map(::JsonPrimitive)))
        })

    private fun JsonObjectBuilder.putRounded(key: String, value: Double?) {
        if (value == null) put(key, JsonNull) else put(key, Math.round(value * 100) / 100.0)
    }

    private companion object {
        const val VALUE = DailyHealthMeasure.VALUE
    }
}
