package app.receptor.broker.health

import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Mass
import androidx.health.connect.client.units.Percentage
import receptor.core.cli.health.ExerciseKind
import receptor.core.cli.health.HealthRecordInput
import java.time.Instant
import java.time.ZoneId

internal val exerciseKinds = mapOf(
    ExerciseKind.STRENGTH to ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING,
    ExerciseKind.WEIGHTLIFTING to ExerciseSessionRecord.EXERCISE_TYPE_WEIGHTLIFTING,
    ExerciseKind.WALKING to ExerciseSessionRecord.EXERCISE_TYPE_WALKING,
    ExerciseKind.RUNNING to ExerciseSessionRecord.EXERCISE_TYPE_RUNNING,
    ExerciseKind.CYCLING to ExerciseSessionRecord.EXERCISE_TYPE_BIKING,
    ExerciseKind.SWIMMING to ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL,
    ExerciseKind.HIIT to ExerciseSessionRecord.EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING,
    ExerciseKind.YOGA to ExerciseSessionRecord.EXERCISE_TYPE_YOGA,
    ExerciseKind.OTHER to ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT,
)

internal fun buildHealthRecord(id: String, input: HealthRecordInput): Record {
    val start = when (val parsed = input.start.getOrThrow()) {
        HealthRecordInput.Start.Now -> Instant.now()
        is HealthRecordInput.Start.At -> parsed.time.toInstant(System::currentTimeMillis, ZoneId::systemDefault)
    }
    val zone = ZoneId.systemDefault().rules.getOffset(start)
    val metadata = Metadata.manualEntry(clientRecordId = id, clientRecordVersion = System.currentTimeMillis())
    fun end(value: Result<HealthRecordInput.End>): Instant {
        return value.getOrThrow().toEndInstant(start, System::currentTimeMillis, ZoneId::systemDefault)
    }
    return when (val body = input.body) {
        is HealthRecordInput.Body.Weight -> WeightRecord(
            time = start, zoneOffset = zone, metadata = metadata,
            weight = Mass.kilograms(body.kg.getOrThrow()),
        )
        is HealthRecordInput.Body.BodyFat -> BodyFatRecord(
            time = start, zoneOffset = zone, metadata = metadata,
            percentage = Percentage(body.percent.getOrThrow()),
        )
        is HealthRecordInput.Body.Exercise -> {
            val end = end(body.end)
            ExerciseSessionRecord(
                startTime = start, startZoneOffset = zone, endTime = end, endZoneOffset = ZoneId.systemDefault().rules.getOffset(end),
                metadata = metadata, exerciseType = exerciseKinds.getValue(body.kind.getOrThrow()), title = body.title, notes = body.notes,
            )
        }
        is HealthRecordInput.Body.Nutrition -> {
            val end = end(body.end)
            val nutrients = body.nutrients.getOrThrow()
            NutritionRecord(
                startTime = start, startZoneOffset = zone, endTime = end, endZoneOffset = ZoneId.systemDefault().rules.getOffset(end),
                metadata = metadata, name = body.title,
                energy = nutrients.kcal?.let { Energy.kilocalories(it) },
                protein = nutrients.proteinG?.let { Mass.grams(it) },
                totalCarbohydrate = nutrients.carbsG?.let { Mass.grams(it) },
                totalFat = nutrients.fatG?.let { Mass.grams(it) },
            )
        }
    }
}
