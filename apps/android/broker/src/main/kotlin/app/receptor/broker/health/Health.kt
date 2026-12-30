package app.receptor.broker.health

import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.BloodGlucoseRecord
import androidx.health.connect.client.records.BloodPressureRecord
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.BodyTemperatureRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ElevationGainedRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.FloorsClimbedRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.HeightRecord
import androidx.health.connect.client.records.HydrationRecord
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.PowerRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RespiratoryRateRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.SpeedRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.Vo2MaxRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.Exit
import receptor.core.cli.Call
import receptor.core.cli.ArgumentParser
import receptor.core.cli.health.HealthQueryInput
import receptor.core.cli.health.WritableHealthType
import receptor.core.cli.Command
import receptor.core.cli.CommandFailure
import receptor.core.cli.Opt
import receptor.core.cli.Tier
import java.lang.reflect.Modifier
import java.time.Instant
import java.time.ZoneId
import kotlin.reflect.KClass

object HealthRecordTypes {
    private class Entry(val type: KClass<out Record>, val noun: String)

    private val entries: Map<String, Entry> = linkedMapOf(
        "steps" to Entry(StepsRecord::class, "steps"),
        "heart_rate" to Entry(HeartRateRecord::class, "heart rate"),
        "resting_heart_rate" to Entry(RestingHeartRateRecord::class, "resting heart rate"),
        "heart_rate_variability" to Entry(HeartRateVariabilityRmssdRecord::class, "heart rate variability"),
        "sleep" to Entry(SleepSessionRecord::class, "sleep"),
        "exercise" to Entry(ExerciseSessionRecord::class, "exercise"),
        "distance" to Entry(DistanceRecord::class, "distance"),
        "active_calories" to Entry(ActiveCaloriesBurnedRecord::class, "active calories"),
        "total_calories" to Entry(TotalCaloriesBurnedRecord::class, "total calories"),
        "floors" to Entry(FloorsClimbedRecord::class, "floors climbed"),
        "elevation" to Entry(ElevationGainedRecord::class, "elevation gained"),
        "speed" to Entry(SpeedRecord::class, "speed"),
        "power" to Entry(PowerRecord::class, "power"),
        "weight" to Entry(WeightRecord::class, "weight"),
        "height" to Entry(HeightRecord::class, "height"),
        "body_fat" to Entry(BodyFatRecord::class, "body fat"),
        "blood_pressure" to Entry(BloodPressureRecord::class, "blood pressure"),
        "blood_glucose" to Entry(BloodGlucoseRecord::class, "blood glucose"),
        "oxygen_saturation" to Entry(OxygenSaturationRecord::class, "oxygen saturation"),
        "respiratory_rate" to Entry(RespiratoryRateRecord::class, "respiratory rate"),
        "body_temperature" to Entry(BodyTemperatureRecord::class, "body temperature"),
        "vo2_max" to Entry(Vo2MaxRecord::class, "VO₂ max"),
        "hydration" to Entry(HydrationRecord::class, "hydration"),
        "nutrition" to Entry(NutritionRecord::class, "nutrition"),
    )

    val all: Map<String, KClass<out Record>> = entries.mapValues { it.value.type }

    private val nounsByPermission: Map<String, String> by lazy {
        entries.values.flatMap { listOf(HealthPermission.getReadPermission(it.type) to it.noun, HealthPermission.getWritePermission(it.type) to it.noun) }.toMap()
    }

    fun toNoun(key: String): String = entries[key]?.noun ?: key.replace('_', ' ')

    fun findNounByPermission(permission: String): String? = nounsByPermission[permission]

    fun requestedPermissions(): Set<String> = readPermissions() + writePermissions()

    fun isReadingOnly(permissions: List<String>): Boolean = permissions.isNotEmpty() && permissions.none { it in writePermissions() }

    fun readPermissions(): Set<String> = all.values.map { HealthPermission.getReadPermission(it) }.toSet() +
        HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY

    val writable: Map<String, KClass<out Record>> = linkedMapOf(
        WritableHealthType.WEIGHT.key to WeightRecord::class,
        WritableHealthType.BODY_FAT.key to BodyFatRecord::class,
        WritableHealthType.EXERCISE.key to ExerciseSessionRecord::class,
        WritableHealthType.NUTRITION.key to NutritionRecord::class,
    )

    private fun writePermissions(): Set<String> = writable.values.map { HealthPermission.getWritePermission(it) }.toSet()

    fun isAvailable(context: Context) = HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE

    fun toJson(value: Any?, depth: Int = 0): JsonElement = when {
        value == null -> JsonNull
        value is String -> JsonPrimitive(value)
        value is Number -> JsonPrimitive(value)
        value is Boolean -> JsonPrimitive(value)
        value is Instant || value is java.time.ZoneOffset || value is java.time.Duration -> JsonPrimitive(value.toString())
        value is Enum<*> -> JsonPrimitive(value.name.lowercase())
        value is Collection<*> -> JsonArray(value.map { toJson(it, depth + 1) })
        value is androidx.health.connect.client.records.metadata.Metadata -> JsonPrimitive(value.dataOrigin.packageName)
        value.javaClass.name.startsWith("androidx.health.connect.client.units.") -> JsonPrimitive(value.toString())
        depth > 4 || !value.javaClass.name.startsWith("androidx.health") -> JsonPrimitive(value.toString())
        else -> buildJsonObject {
            value.javaClass.methods
                .filter { m -> m.parameterCount == 0 && m.name.startsWith("get") && m.name != "getClass" && !Modifier.isStatic(m.modifiers) }
                .sortedBy { it.name }
                .forEach { m ->
                    val key = m.name.removePrefix("get").replaceFirstChar { it.lowercase() }
                        .replace(Regex("([A-Z])")) { "_" + it.value.lowercase() }
                    val v = BrokerLog.catchAndRecordFailure("Health record field reading failed") { m.invoke(value) }.getOrNull() ?: return@forEach
                    put(if (key == "metadata") "source" else key, toJson(v, depth + 1))
                }
        }
    }
}

internal suspend fun healthClient(app: BrokerApp): HealthConnectClient {
    if (!HealthRecordTypes.isAvailable(app)) throw CommandFailure(Exit.UNAVAILABLE, "Health Connect isn't available on this phone")
    return HealthConnectClient.getOrCreate(app)
}

class HealthTypes(private val app: BrokerApp) : Command() {
    override val name = "health types"
    override val summary = "Health Connect record types and which ones Receptor may read"
    override val tier = Tier.METADATA

    override suspend fun run(call: Call): Int {
        call.emitList(HealthAccess.open(app, healthClient(app)).toTypeRows())
        return Exit.OK
    }
}

class HealthRead(private val app: BrokerApp) : Command() {
    override val arguments = ArgumentParser { args, record -> HealthQueryInput.parseRead(args, HealthRecordTypes.all.keys, record) }
    override fun describe(call: Call) = receptor.core.cli.Description("Read health data",
        done = "Read " + HealthRecordTypes.toNoun(call.arguments(arguments).name) + " from Health Connect")
    override val name = "health read"
    override val usage = "<type>"
    override val summary = "Read Health Connect records (default: last 24 hours)"
    override val tier = Tier.READ
    override val listing = true
    override val details = "Types: ${HealthRecordTypes.all.keys.joinToString(", ")}."

    override suspend fun run(call: Call): Int {
        val input = call.arguments(arguments)
        val name = input.type.getOrThrow().name
        val type = HealthRecordTypes.all.getValue(name)
        val client = healthClient(app)
        HealthAccess.open(app, client).requireRead(name, type)
        val since = input.since.getOrThrow().toInstant(System::currentTimeMillis, ZoneId::systemDefault)
        val limit = (call.limit ?: DEFAULT_LIMIT).coerceIn(1, MAX_LIMIT)
        val records = client.listRecords(type, TimeRangeFilter.after(since), limit + 1)
        val rows = records.take(limit).map { HealthRecordTypes.toJson(it) as JsonObject }
        if (records.size > limit) call.io.err("There are more records. Raise --limit or move --since later.")
        call.emitList(rows, empty = "(no $name records since $since)")
        return Exit.OK
    }

    private companion object {
        const val DEFAULT_LIMIT = 1000
        const val MAX_LIMIT = 100_000
    }
}

internal suspend fun <T : Record> HealthConnectClient.listRecords(type: KClass<T>, range: TimeRangeFilter, limit: Int): List<T> {
    val records = mutableListOf<T>()
    var page: String? = null
    do {
        val response = readRecords(ReadRecordsRequest(type, range, pageSize = minOf(limit, MAX_PAGE_SIZE), pageToken = page))
        records += response.records
        page = response.pageToken
    } while (page != null && records.size < limit)
    return records.take(limit)
}

private const val MAX_PAGE_SIZE = 5000

internal suspend fun deleteOnlyReceptorsOwnRecords(client: HealthConnectClient, type: KClass<out Record>, receptorClientIds: List<String>) {
    client.deleteRecords(type, recordIdsList = emptyList(), clientRecordIdsList = receptorClientIds)
}

internal suspend fun writableClient(app: BrokerApp, input: WritableHealthType): Pair<HealthConnectClient, KClass<out Record>> {
    val name = input.key
    val type = HealthRecordTypes.writable.getValue(name)
    val client = healthClient(app)
    HealthAccess.open(app, client).requireWrite(name, type)
    return client to type
}

class HealthDelete internal constructor(
    private val app: BrokerApp,
    private val openClient: suspend (WritableHealthType) -> Pair<HealthConnectClient, KClass<out Record>>,
) : Command() {
    constructor(app: BrokerApp) : this(app, { writableClient(app, it) })
    override val arguments = ArgumentParser(HealthQueryInput::parseDelete)
    override fun describe(call: Call): receptor.core.cli.Description {
        val noun = HealthRecordTypes.toNoun(call.arguments(arguments).name)
        val n = call.extra["count"]?.toIntOrNull() ?: call.arguments(arguments).idCount
        return receptor.core.cli.Description("Delete from Health Connect", listOf("Kind" to noun, "Entries" to n.toString()),
            done = if (n == 1) "Deleted ${article(noun)} $noun entry" else "Deleted $n $noun entries")
    }
    override val name = "health delete"
    override val usage = "<type>"
    override val summary = "Remove records Receptor wrote, by --id or by date"
    override val tier = Tier.ACT
    override fun outbound(call: Call) = null
    override val options = listOf(
        Opt("id", "ID", "the ID given to 'health write' (repeatable)"),
        Opt("since", "DATE", "every entry Receptor wrote from this date (with --until)"),
        Opt("until", "DATE", "…up to this date"),
    )
    override val details = "You can delete entries you wrote. The owner can put them back from Activity for 30 days."

    override suspend fun run(call: Call): Int = app.health.withWriteLock { delete(call) }

    private suspend fun delete(call: Call): Int {
        val input = call.arguments(arguments)
        val writableType = input.type.getOrThrow()
        val name = writableType.key
        val (client, type) = openClient(writableType)
        val connectionId = call.caller.connectionId
        val ids = when (val target = input.target) {
            is HealthQueryInput.DeleteTarget.Ids -> target.values.filter { app.health.findOwner(name, it) == connectionId }
            is HealthQueryInput.DeleteTarget.Range -> {
                val from = target.from.getOrThrow().toInstant(System::currentTimeMillis, ZoneId::systemDefault).toEpochMilli()
                val until = target.until.getOrThrow().toEpochMillis(System::currentTimeMillis, ZoneId::systemDefault)
                app.health.idsBetween(name, connectionId, from, until)
            }
        }
        if (ids.isEmpty()) { call.out("0 entries match; nothing deleted"); return Exit.OK }
        val items = ids.map { id ->
            val before = prior(app, client, name, id)
            HealthStore.Item(name, id, (before as? Prior.Known)?.fields, connectionId, known = before is Prior.Known && before.fields != null)
        }
        deleteOnlyReceptorsOwnRecords(client, type, ids)
        ids.forEach { app.health.forget(name, it) }
        app.health.remember("deleted", items)?.let { call.extra["undo"] = it }
        call.extra["count"] = ids.size.toString()
        call.out("${ids.size} of ${ids.size} deleted")
        return Exit.OK
    }
}

fun article(word: String) = if (word.firstOrNull()?.lowercaseChar() in setOf('a', 'e', 'i', 'o', 'u')) "an" else "a"
