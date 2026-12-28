package app.receptor.broker

import app.receptor.broker.health.buildHealthRecord
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Metadata
import receptor.core.cli.health.HealthRecordInput
import receptor.core.cli.health.WritableHealthType
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class HealthRecordTest {
    private val start = Instant.parse("2026-11-01T00:00:00Z")
    private fun record(type: WritableHealthType, fields: Map<String, String>) = buildHealthRecord("record-id",
        HealthRecordInput.parse(type, mapOf("id" to "record-id", "time" to start.toString()) + fields, "") {})

    @Test fun exerciseRecordsCarryTheAndroidExerciseConstantForEachAcceptedKind() {
        val expected = listOf(
            "strength" to ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING,
            "weightlifting" to ExerciseSessionRecord.EXERCISE_TYPE_WEIGHTLIFTING,
            "walking" to ExerciseSessionRecord.EXERCISE_TYPE_WALKING,
            "running" to ExerciseSessionRecord.EXERCISE_TYPE_RUNNING,
            "cycling" to ExerciseSessionRecord.EXERCISE_TYPE_BIKING,
            "swimming" to ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL,
            "hiit" to ExerciseSessionRecord.EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING,
            "yoga" to ExerciseSessionRecord.EXERCISE_TYPE_YOGA,
            "other" to ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT,
        )
        for ((kind, exerciseType) in expected) {
            val record = assertIs<ExerciseSessionRecord>(record(WritableHealthType.EXERCISE,
                mapOf("kind" to kind, "minutes" to "2", "title" to "Session", "notes" to "Note")))
            assertEquals(exerciseType, record.exerciseType, kind)
            assertEquals(start, record.startTime)
            assertEquals(start.plusSeconds(120), record.endTime)
            assertEquals("Session", record.title)
            assertEquals("Note", record.notes)
        }
    }

    @Test fun recordsCarryTheOriginalClientIdManualEntryAndCurrentVersion() {
        val beforeMs = System.currentTimeMillis()
        val records = listOf(
            record(WritableHealthType.WEIGHT, mapOf("kg" to "82.5")),
            record(WritableHealthType.BODY_FAT, mapOf("percent" to "23")),
            record(WritableHealthType.EXERCISE, emptyMap()),
            record(WritableHealthType.NUTRITION, mapOf("kcal" to "5")),
        )
        val afterMs = System.currentTimeMillis()
        for (record in records) {
            assertEquals("record-id", record.metadata.clientRecordId)
            assertEquals(Metadata.RECORDING_METHOD_MANUAL_ENTRY, record.metadata.recordingMethod)
            assertTrue(record.metadata.clientRecordVersion in beforeMs..afterMs)
        }
        assertEquals(start, assertIs<WeightRecord>(records[0]).time)
        assertEquals(82.5, assertIs<WeightRecord>(records[0]).weight.inKilograms)
        assertEquals(23.0, assertIs<BodyFatRecord>(records[1]).percentage.value)
        assertEquals(start.plusSeconds(3600), assertIs<ExerciseSessionRecord>(records[2]).endTime)
        assertEquals(start.plusSeconds(60), assertIs<NutritionRecord>(records[3]).endTime)
    }

    @Test fun nutritionRecordsCarryTheParsedUnitsAndMealName() {
        val record = assertIs<NutritionRecord>(record(WritableHealthType.NUTRITION,
            mapOf("kcal" to "100", "protein" to "2", "carbs" to "3", "fat" to "4", "title" to "Meal")))
        assertEquals("Meal", record.name)
        assertEquals(100.0, record.energy?.inKilocalories)
        assertEquals(2.0, record.protein?.inGrams)
        assertEquals(3.0, record.totalCarbohydrate?.inGrams)
        assertEquals(4.0, record.totalFat?.inGrams)
    }
}
