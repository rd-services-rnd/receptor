package app.receptor.broker

import android.app.Instrumentation
import android.os.Bundle
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Mass
import androidx.health.connect.client.units.Percentage
import app.receptor.broker.health.DailyHealth
import app.receptor.broker.health.dailyHealthMeasures
import app.receptor.uikit.check.DeviceCheckRun
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class HealthDailyInstrumentation : Instrumentation() {
    private val run = DeviceCheckRun(this)
    private val zone = ZoneId.systemDefault()
    private val yesterday = LocalDate.now(zone).minusDays(1)

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        waitForIdleSync()
        listOf(BodyFatRecord::class, ExerciseSessionRecord::class, NutritionRecord::class)
            .flatMap { listOf(HealthPermission.getReadPermission(it), HealthPermission.getWritePermission(it)) }
            .forEach { uiAutomation.grantRuntimePermission(targetContext.packageName, it) }
        run.check("daily figures") { runBlocking { verify(HealthConnectClient.getOrCreate(targetContext)) } }
        run.finish()
    }

    private suspend fun verify(client: HealthConnectClient) {
        val ids = client.insertRecords(buildRecords()).recordIdsList
        try {
            check(readYesterday(client, "body_fat") == mapOf("value" to "21.5", "unit" to "%")) { "Body fat ${readYesterday(client, "body_fat")}" }
            check(readYesterday(client, "exercise") == mapOf("value" to "60.0", "count" to "1", "unit" to "min", "measure" to "workout time from start to end")) { "Exercise ${readYesterday(client, "exercise")}" }
            check(readYesterday(client, "nutrition") == mapOf("value" to "700.0", "protein_g" to "30.0", "carbohydrate_g" to "80.0", "fat_g" to "20.0", "unit" to "kcal")) { "Nutrition ${readYesterday(client, "nutrition")}" }
        } finally {
            val own = ids.toMutableList()
            listOf(BodyFatRecord::class to 2, ExerciseSessionRecord::class to 2, NutritionRecord::class to 2).forEach { (type, count) ->
                client.deleteRecords(type, own.take(count), emptyList())
                repeat(count) { own.removeAt(0) }
            }
        }
        check(DailyHealth(client, zone).listRows(dailyHealthMeasures.getValue("body_fat"), yesterday, yesterday).isEmpty()) { "Days with nothing are still listed" }
    }

    private suspend fun readYesterday(client: HealthConnectClient, type: String): Map<String, String> {
        val rows: List<JsonObject> = DailyHealth(client, zone).listRows(dailyHealthMeasures.getValue(type), yesterday, yesterday).map { it.json }
        return rows.single().filterKeys { it != "date" && it != "sources" }.mapValues { it.value.jsonPrimitive.content }
    }

    private fun buildRecords() = listOf(
        BodyFatRecord(toInstant(8, 0), null, Percentage(21.0), Metadata.manualEntry()),
        BodyFatRecord(toInstant(20, 0), null, Percentage(22.0), Metadata.manualEntry()),
        buildWorkout(toInstant(9, 0), toInstant(9, 45)),
        buildWorkout(toInstant(9, 30), toInstant(10, 0)),
        buildMeal(12, kcal = 500.0, proteinG = 20.0, carbsG = 60.0, fatG = 15.0),
        buildMeal(18, kcal = 200.0, proteinG = 10.0, carbsG = 20.0, fatG = 5.0),
    )

    private fun buildWorkout(start: Instant, end: Instant) =
        ExerciseSessionRecord(start, null, end, null, Metadata.manualEntry(), ExerciseSessionRecord.EXERCISE_TYPE_RUNNING)

    private fun buildMeal(hour: Int, kcal: Double, proteinG: Double, carbsG: Double, fatG: Double) = NutritionRecord(
        startTime = toInstant(hour, 0), startZoneOffset = null, endTime = toInstant(hour, 10), endZoneOffset = null, metadata = Metadata.manualEntry(),
        energy = Energy.kilocalories(kcal), protein = Mass.grams(proteinG), totalCarbohydrate = Mass.grams(carbsG), totalFat = Mass.grams(fatG),
    )

    private fun toInstant(hour: Int, minute: Int): Instant = yesterday.atTime(LocalTime.of(hour, minute)).atZone(zone).toInstant()
}
