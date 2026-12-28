package app.receptor.broker.health

import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import androidx.health.connect.client.HealthConnectClient
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.Exit
import receptor.core.cli.ArgumentParser
import receptor.core.cli.Call
import receptor.core.cli.Command
import receptor.core.cli.CommandFailure
import receptor.core.cli.Opt
import receptor.core.cli.Tier
import receptor.core.cli.health.HealthRecordInput
import receptor.core.cli.health.HealthWriteInput
import receptor.core.cli.health.WritableHealthType

class HealthWrite internal constructor(
    private val app: BrokerApp,
    private val openClient: suspend (WritableHealthType) -> HealthConnectClient,
) : Command() {
    constructor(app: BrokerApp) : this(app, { writableClient(app, it).first })
    override val arguments = ArgumentParser { args, record -> HealthWriteInput.parse(args, record) }

    override fun describe(call: Call): receptor.core.cli.Description {
        val input = call.arguments(arguments)
        val type = input.name
        val noun = HealthRecordTypes.toNoun(type)
        if (input.hasFromOption) {
            val n = call.extra["count"] ?: "several"
            return receptor.core.cli.Description("Add to Health Connect", listOf("Kind" to noun, "Entries" to n), done = "Added $n $noun entries")
        }
        val value = valueOf(type) { input.fields[it] }
        return receptor.core.cli.Description("Add to Health Connect", listOfNotNull("Kind" to noun, value?.let { "Value" to it }, input.fields["time"]?.let { "When" to it }),
            done = (if (call.extra["changed"] == "1") "Changed ${article(noun)} $noun entry" else "Added ${article(noun)} $noun entry") + (value?.let { ": $it" } ?: ""))
    }
    override val name = "health write"
    override val usage = "<type>"
    override val summary = "Add or update Health Connect records: weight, body_fat, exercise, nutrition"
    override val tier = Tier.ACT
    override val options = listOf(
        Opt("id", "ID", "your own ID for the record, e.g. weight-2026-11-09; writing the same ID again updates it (required)"),
        Opt("from", "FILE|-", "many records: JSON Lines, one object a line with the same names as these options (id, kg, time…)"),
        Opt("time", "WHEN", "when it happened (2026-11-09T07:30, ISO instant or 2h); default now. For exercise and nutrition, the start"),
        Opt("end", "WHEN", "exercise and nutrition: when it ended (default: --minutes after the start)"),
        Opt("minutes", "N", "exercise and nutrition: length in minutes if --end isn't given (default 60 for exercise, 1 for nutrition)"),
        Opt("kg", "KG", "weight: kilograms"),
        Opt("percent", "PCT", "body_fat: percentage"),
        Opt("kind", "KIND", "exercise: ${exerciseKinds.keys.joinToString("|") { it.key }} (default strength)"),
        Opt("title", "TEXT", "exercise: title, e.g. Upper A; nutrition: name of the food or meal"),
        Opt("notes", "TEXT", "exercise: notes"),
        Opt("kcal", "KCAL", "nutrition: energy"),
        Opt("protein", "G", "nutrition: protein grams"),
        Opt("carbs", "G", "nutrition: carbohydrate grams"),
        Opt("fat", "G", "nutrition: fat grams"),
    )
    override val details = """
        Records are marked as manual entries from Receptor. Writing an ID again changes that entry.
        The owner can undo any change from Activity for 30 days.
          receptor health write weight --id weight-2026-11-10 --kg 82.4
          receptor health write weight --from - <<'EOF'
          {"id":"weight-2026-11-04","kg":82.9,"time":"2026-11-04T07:10"}
          EOF
    """.trimIndent()

    override suspend fun run(call: Call): Int = app.health.withWriteLock { write(call) }

    private suspend fun write(call: Call): Int {
        val input = call.arguments(arguments)
        val type = input.type.getOrThrow()
        val name = type.key
        val client = openClient(type)
        val items = when (val source = input.source.getOrThrow()) {
            is HealthWriteInput.Source.Record -> listOf(source.input)
            HealthWriteInput.Source.Stdin -> HealthWriteInput.parseRecords(call.io.stdin(), type) {
                BrokerLog.recordFailure(it)
            }
        }
        val connectionId = call.caller.connectionId
        for (item in items) {
            item.id.getOrNull()?.let { app.health.requireWritableId(name, it, connectionId) }
        }
        val undo = mutableListOf<HealthStore.Item>()
        var done = 0
        try {
            for (f in items) {
                val id = f.id.getOrThrow()
                val fields = f.buildFieldsWithResolvedTimes(System::currentTimeMillis, java.time.ZoneId::systemDefault)
                val record = buildHealthRecord(id, HealthRecordInput.parse(type, fields, "") { BrokerLog.recordFailure(it) })
                val before = prior(app, client, name, id)
                client.insertRecords(listOf(record))
                app.health.keep(name, id, connectionId, { fields[it] }, OPTION_NAMES)
                undo += HealthStore.Item(name, id, (before as? Prior.Known)?.fields, connectionId, known = before is Prior.Known)
                done++
            }
        } catch (e: CommandFailure) {
            if (items.size == 1) throw e
            throw CommandFailure(e.code, "$done of ${items.size} added; item ${done + 1} failed: ${e.message}; ${done + 2} to ${items.size} not tried")
        } finally {
            if (undo.isNotEmpty()) app.health.remember(if (undo.all { it.before == null && it.known }) "added" else "changed", undo)?.let { call.extra["undo"] = it }
            call.extra["count"] = undo.size.toString()
            if (undo.size == 1 && undo[0].before != null) call.extra["changed"] = "1"
        }
        if (items.size == 1) call.emit(buildJsonObject { put("written", name); put("id", undo.single().id) })
        else call.out("${undo.size} of ${items.size} added")
        return Exit.OK
    }

    suspend fun restore(name: String, id: String, connectionId: String, fields: Map<String, String>) {
        val type = WritableHealthType.parse(name)
        val client = openClient(type)
        val input = HealthRecordInput.parse(type, fields + ("id" to id), "") {
            BrokerLog.recordFailure(it)
        }
        client.insertRecords(listOf(buildHealthRecord(id, input)))
        app.health.keep(name, id, connectionId, { fields[it] }, OPTION_NAMES)
    }

    companion object {
        val OPTION_NAMES = HealthRecordInput.OPTION_NAMES

        fun valueOf(type: String, get: (String) -> String?): String? = when (type) {
            "weight" -> get("kg")?.let { "$it kg" }
            "body_fat" -> get("percent")?.let { "$it%" }
            "exercise" -> (get("kind") ?: "strength") + (get("minutes")?.let { ", $it min" } ?: "")
            "nutrition" -> listOfNotNull(get("title"), get("kcal")?.let { "$it kcal" }).joinToString(", ").ifEmpty { null }
            else -> null
        }
    }
}
