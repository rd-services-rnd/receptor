package app.receptor.broker

import app.receptor.broker.health.buildHealthRecord
import app.receptor.broker.health.fieldsOf
import android.util.Log
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.metadata.Metadata

internal object HealthRecordChecks {
    fun verify() {
        val fields = mapOf("time" to "2026-11-01T00:00:00Z")
        fun record(type: String, values: Map<String, String>): Record {
            val input = receptor.core.cli.health.HealthRecordInput.parse(
                receptor.core.cli.health.WritableHealthType.parse(type), fields + values + ("id" to "boundary-record"), "",
            ) { Log.w("ReceptorCommands", it) }
            return buildHealthRecord("boundary-record", input)
        }

        fun valid(type: String, values: Map<String, String>, expected: Map<String, String>, exerciseType: Int? = null) {
            val beforeMs = System.currentTimeMillis()
            val record = record(type, values)
            val afterMs = System.currentTimeMillis()
            check(record.metadata.clientRecordId == "boundary-record")
            check(record.metadata.recordingMethod == Metadata.RECORDING_METHOD_MANUAL_ENTRY)
            check(record.metadata.clientRecordVersion in beforeMs..afterMs)
            if (exerciseType != null) check((record as ExerciseSessionRecord).exerciseType == exerciseType)
            check(fieldsOf(record) == fields + expected) { "Unexpected $type record" }
        }
        fun invalid(type: String, values: Map<String, String>, message: String) {
            val failure = try { record(type, values); null } catch (failure: receptor.core.cli.CommandFailure) { failure }
            check(failure?.code == receptor.core.Exit.USAGE && failure.message == message) { "Unexpected $type refusal: ${failure?.message}" }
        }
        valid("weight", mapOf("kg" to "82.5"), mapOf("kg" to "82.5"))
        valid("body_fat", mapOf("percent" to "23"), mapOf("percent" to "23.0"))
        valid("exercise", mapOf("minutes" to "bad"), mapOf("end" to "2026-11-01T01:00:00Z", "kind" to "strength"), ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING)
        valid("exercise", mapOf("kind" to "yoga", "minutes" to "2", "title" to "Session", "notes" to "Note"),
            mapOf("end" to "2026-11-01T00:02:00Z", "kind" to "yoga", "title" to "Session", "notes" to "Note"), ExerciseSessionRecord.EXERCISE_TYPE_YOGA)
        valid("nutrition", mapOf("kcal" to "0", "protein" to "2", "carbs" to "3", "fat" to "4", "title" to "Meal"),
            mapOf("end" to "2026-11-01T00:01:00Z", "title" to "Meal", "kcal" to "0.0", "protein" to "2.0", "carbs" to "3.0", "fat" to "4.0"))
        valid("nutrition", mapOf("kcal" to "5", "minutes" to "9223372036854775808"), mapOf("end" to "2026-11-01T00:01:00Z", "kcal" to "5.0"))
        invalid("weight", emptyMap(), "weight needs kg")
        invalid("weight", mapOf("kg" to "bad"), "kg needs a number, got 'bad'")
        invalid("weight", mapOf("kg" to "19"), "kg must be between 20.0 and 400.0, got 19")
        invalid("body_fat", emptyMap(), "body_fat needs percent")
        invalid("body_fat", mapOf("percent" to "81"), "percent must be between 1.0 and 80.0, got 81")
        invalid("exercise", mapOf("kind" to "bad", "minutes" to "0"), "the end must be after the start")
        invalid("exercise", mapOf("kind" to "bad"), "unknown kind 'bad'; use strength, weightlifting, walking, running, cycling, swimming, hiit, yoga, other")
        invalid("nutrition", emptyMap(), "nutrition needs at least one of kcal, protein, carbs, fat")
        invalid("nutrition", mapOf("kcal" to "bad", "protein" to "bad"), "kcal needs a number, got 'bad'")
        invalid("nutrition", mapOf("protein" to "bad", "carbs" to "bad"), "protein needs a number, got 'bad'")
        invalid("nutrition", mapOf("carbs" to "bad", "fat" to "bad"), "carbs needs a number, got 'bad'")
        invalid("nutrition", mapOf("fat" to "-1"), "fat must be between 0.0 and 2000.0, got -1")
    }
}
