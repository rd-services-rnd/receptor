package app.receptor.broker.health

import androidx.health.connect.client.aggregate.AggregateMetric
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.FloorsClimbedRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.HydrationRecord
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.Vo2MaxRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Length
import androidx.health.connect.client.units.Mass
import androidx.health.connect.client.units.Volume
import receptor.core.cli.health.HealthReading
import receptor.core.cli.health.HealthSession
import java.time.Duration
import kotlin.reflect.KClass

internal sealed class DailyHealthMeasure(val unit: String, val meaning: String?) {
    class Field(val key: String, val metric: AggregateMetric<*>, val toNumber: (Any) -> Double)

    class Totals(unit: String, val fields: List<Field>) : DailyHealthMeasure(unit, null) {
        constructor(unit: String, metric: AggregateMetric<*>, toNumber: (Any) -> Double) : this(unit, listOf(Field(VALUE, metric, toNumber)))
    }

    class Average<T : Record>(unit: String, meaning: String?, val type: KClass<T>, val toReading: (T) -> HealthReading) : DailyHealthMeasure(unit, meaning)

    class Workouts(unit: String, meaning: String, val type: KClass<ExerciseSessionRecord>, val toSession: (ExerciseSessionRecord) -> HealthSession) :
        DailyHealthMeasure(unit, meaning)

    companion object {
        const val VALUE = "value"
    }
}

private const val MINUTES_PER_HOUR = 60.0
private val toWhole: (Any) -> Double = { (it as Long).toDouble() }
private val toKcal: (Any) -> Double = { (it as Energy).inKilocalories }
private val toGrams: (Any) -> Double = { (it as Mass).inGrams }

internal val dailyHealthMeasures: Map<String, DailyHealthMeasure> = linkedMapOf(
    "steps" to DailyHealthMeasure.Totals("steps", StepsRecord.COUNT_TOTAL, toWhole),
    "distance" to DailyHealthMeasure.Totals("m", DistanceRecord.DISTANCE_TOTAL) { (it as Length).inMeters },
    "floors" to DailyHealthMeasure.Totals("floors", FloorsClimbedRecord.FLOORS_CLIMBED_TOTAL) { it as Double },
    "active_calories" to DailyHealthMeasure.Totals("kcal", ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL, toKcal),
    "total_calories" to DailyHealthMeasure.Totals("kcal", TotalCaloriesBurnedRecord.ENERGY_TOTAL, toKcal),
    "exercise" to DailyHealthMeasure.Workouts("min", "workout time from start to end", ExerciseSessionRecord::class) {
        HealthSession(it.startTime.toEpochMilli(), it.endTime.toEpochMilli(), it.metadata.dataOrigin.packageName)
    },
    "sleep" to DailyHealthMeasure.Totals("h", SleepSessionRecord.SLEEP_DURATION_TOTAL) { (it as Duration).toMinutes() / MINUTES_PER_HOUR },
    "heart_rate" to DailyHealthMeasure.Totals(
        "bpm",
        listOf(
            DailyHealthMeasure.Field("avg", HeartRateRecord.BPM_AVG, toWhole),
            DailyHealthMeasure.Field("min", HeartRateRecord.BPM_MIN, toWhole),
            DailyHealthMeasure.Field("max", HeartRateRecord.BPM_MAX, toWhole),
        ),
    ),
    "resting_heart_rate" to DailyHealthMeasure.Totals("bpm", RestingHeartRateRecord.BPM_AVG, toWhole),
    "heart_rate_variability" to DailyHealthMeasure.Average("ms", "RMSSD", HeartRateVariabilityRmssdRecord::class) {
        HealthReading(it.time.toEpochMilli(), it.heartRateVariabilityMillis, it.metadata.dataOrigin.packageName)
    },
    "vo2_max" to DailyHealthMeasure.Average("ml/kg/min", null, Vo2MaxRecord::class) {
        HealthReading(it.time.toEpochMilli(), it.vo2MillilitersPerMinuteKilogram, it.metadata.dataOrigin.packageName)
    },
    "weight" to DailyHealthMeasure.Totals("kg", WeightRecord.WEIGHT_AVG) { (it as Mass).inKilograms },
    "body_fat" to DailyHealthMeasure.Average("%", null, BodyFatRecord::class) {
        HealthReading(it.time.toEpochMilli(), it.percentage.value, it.metadata.dataOrigin.packageName)
    },
    "nutrition" to DailyHealthMeasure.Totals(
        "kcal",
        listOf(
            DailyHealthMeasure.Field(DailyHealthMeasure.VALUE, NutritionRecord.ENERGY_TOTAL, toKcal),
            DailyHealthMeasure.Field("protein_g", NutritionRecord.PROTEIN_TOTAL, toGrams),
            DailyHealthMeasure.Field("carbohydrate_g", NutritionRecord.TOTAL_CARBOHYDRATE_TOTAL, toGrams),
            DailyHealthMeasure.Field("fat_g", NutritionRecord.TOTAL_FAT_TOTAL, toGrams),
        ),
    ),
    "hydration" to DailyHealthMeasure.Totals("l", HydrationRecord.VOLUME_TOTAL) { (it as Volume).inLiters },
)
