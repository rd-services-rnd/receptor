package app.receptor.broker.health

import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.DataOrigin
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import kotlin.reflect.KClass

private const val RECORDS_PER_PAGE = 5000

sealed interface Prior {
    data class Known(val fields: Map<String, String>?) : Prior
    data object Unknown : Prior
}

suspend fun prior(app: BrokerApp, client: HealthConnectClient, type: String, id: String): Prior {
    app.health.copy(type, id)?.let { return Prior.Known(it) }
    val cls = HealthRecordTypes.writable[type] ?: return Prior.Unknown
    return runCatching {
        Prior.Known(findOwnRecord(client, cls, app.packageName, id)?.let(::fieldsOf))
    }.onFailure { BrokerLog.recordFailure("Could not read prior health record") }.getOrDefault(Prior.Unknown)
}

internal suspend fun findOwnRecord(client: HealthConnectClient, type: KClass<out Record>, packageName: String, clientRecordId: String): Record? {
    var page: String? = null
    do {
        val response = client.readRecords(ReadRecordsRequest(type,
            timeRangeFilter = TimeRangeFilter.after(java.time.Instant.EPOCH),
            dataOriginFilter = setOf(DataOrigin(packageName)),
            pageSize = RECORDS_PER_PAGE,
            pageToken = page))
        response.records.firstOrNull { it.metadata.clientRecordId == clientRecordId }?.let { return it }
        page = response.pageToken
    } while (page != null)
    return null
}

fun fieldsOf(r: Record): Map<String, String> = buildMap {
    when (r) {
        is WeightRecord -> { put("time", r.time.toString()); put("kg", r.weight.inKilograms.toString()) }
        is BodyFatRecord -> { put("time", r.time.toString()); put("percent", r.percentage.value.toString()) }
        is ExerciseSessionRecord -> {
            put("time", r.startTime.toString()); put("end", r.endTime.toString())
            exerciseKinds.entries.firstOrNull { it.value == r.exerciseType }?.let { put("kind", it.key.key) }
            r.title?.let { put("title", it) }; r.notes?.let { put("notes", it) }
        }
        is NutritionRecord -> {
            put("time", r.startTime.toString()); put("end", r.endTime.toString())
            r.name?.let { put("title", it) }
            r.energy?.let { put("kcal", it.inKilocalories.toString()) }
            r.protein?.let { put("protein", it.inGrams.toString()) }
            r.totalCarbohydrate?.let { put("carbs", it.inGrams.toString()) }
            r.totalFat?.let { put("fat", it.inGrams.toString()) }
        }
        else -> Unit
    }
}

fun interface Fields { fun get(name: String): String? }
