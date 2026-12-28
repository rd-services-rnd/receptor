package receptor.core.cli

import receptor.core.Exit
import receptor.core.cli.health.ExerciseKind
import receptor.core.cli.health.HealthRecordInput
import receptor.core.cli.SinceTime
import receptor.core.cli.health.WritableHealthType
import java.time.Instant
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

class HealthRecordInputTest {
    private val zone = ZoneId.of("UTC")
    private val start = Instant.parse("2026-11-01T00:00:00Z")
    private val failures = mutableListOf<String>()

    private fun parse(type: WritableHealthType, fields: Map<String, String> = emptyMap(), prefix: String = "") =
        HealthRecordInput.parse(type, mapOf("id" to " entry ", "time" to start.toString()) + fields, prefix, failures::add)

    @Test fun parsesNumbersWithoutChangingAcceptedSpelling() {
        for (value in listOf("20", "400", " 82.5 ", "+82.5", "8.25e1", "0x1.4ap6")) {
            val input = parse(WritableHealthType.WEIGHT, mapOf("kg" to value))
            assertEquals("entry", input.id.getOrThrow())
            assertEquals(start, assertIs<HealthRecordInput.Start.At>(input.start.getOrThrow()).time.toInstant({ 0 }, { zone }))
            val kg = assertIs<HealthRecordInput.Body.Weight>(input.body).kg.getOrThrow()
            assertEquals(value.toDouble(), kg)
            assertEquals(value, input.fields["kg"])
        }
        assertTrue(failures.isEmpty())
    }

    @Test fun keepsNumericErrorsAndNutritionFieldOrder() {
        val cases = listOf(
            Triple(WritableHealthType.WEIGHT, mapOf("kg" to "NaN"), "kg must be between 20.0 and 400.0, got NaN"),
            Triple(WritableHealthType.BODY_FAT, mapOf("percent" to "NaN"), "percent must be between 1.0 and 80.0, got NaN"),
            Triple(WritableHealthType.NUTRITION, mapOf("fat" to "NaN"), "fat must be between 0.0 and 2000.0, got NaN"),
            Triple(WritableHealthType.WEIGHT, emptyMap(), "weight needs kg"),
            Triple(WritableHealthType.WEIGHT, mapOf("kg" to "bad"), "kg needs a number, got 'bad'"),
            Triple(WritableHealthType.WEIGHT, mapOf("kg" to "Infinity"), "kg must be between 20.0 and 400.0, got Infinity"),
            Triple(WritableHealthType.BODY_FAT, emptyMap(), "body_fat needs percent"),
            Triple(WritableHealthType.BODY_FAT, mapOf("percent" to "0"), "percent must be between 1.0 and 80.0, got 0"),
            Triple(WritableHealthType.NUTRITION, emptyMap(), "nutrition needs at least one of kcal, protein, carbs, fat"),
            Triple(WritableHealthType.NUTRITION, mapOf("kcal" to "bad", "protein" to "bad"), "kcal needs a number, got 'bad'"),
            Triple(WritableHealthType.NUTRITION, mapOf("protein" to "bad", "carbs" to "bad"), "protein needs a number, got 'bad'"),
            Triple(WritableHealthType.NUTRITION, mapOf("carbs" to "bad", "fat" to "bad"), "carbs needs a number, got 'bad'"),
            Triple(WritableHealthType.NUTRITION, mapOf("fat" to "2001"), "fat must be between 0.0 and 2000.0, got 2001"),
        )
        for ((type, fields, expected) in cases) {
            val input = parse(type, fields)
            val failure = assertFailsWith<CommandFailure> {
                when (val body = input.body) {
                    is HealthRecordInput.Body.Weight -> body.kg.getOrThrow()
                    is HealthRecordInput.Body.BodyFat -> body.percent.getOrThrow()
                    is HealthRecordInput.Body.Nutrition -> body.nutrients.getOrThrow()
                    is HealthRecordInput.Body.Exercise -> body.kind.getOrThrow()
                }
            }
            assertEquals(Exit.USAGE, failure.code)
            assertEquals(expected, failure.message)
        }
        assertEquals(List(cases.size) { "Invalid command arguments" }, failures)
    }

    @Test fun keepsDurationFallbacksExplicitEndsAndEndBeforeKindValidation() {
        for (minutes in listOf<String?>(null, "bad", "1.5", "9223372036854775808")) {
            val body = assertIs<HealthRecordInput.Body.Exercise>(parse(WritableHealthType.EXERCISE, minutes?.let { mapOf("minutes" to it) }.orEmpty()).body)
            assertEquals(start.plusSeconds(3600), body.end.getOrThrow().toEndInstant(start, { 0 }, { zone }))
            assertEquals(ExerciseKind.STRENGTH, body.kind.getOrThrow())
        }
        val explicit = assertIs<HealthRecordInput.Body.Exercise>(parse(WritableHealthType.EXERCISE,
            mapOf("end" to "2026-11-01T02:00:00Z", "minutes" to "9223372036854775807", "kind" to "yoga")).body)
        assertEquals(start.plusSeconds(7200), explicit.end.getOrThrow().toEndInstant(start, { 0 }, { zone }))
        assertEquals(ExerciseKind.YOGA, explicit.kind.getOrThrow())
        val bad = assertIs<HealthRecordInput.Body.Exercise>(parse(WritableHealthType.EXERCISE, mapOf("minutes" to "0", "kind" to "bad")).body)
        assertEquals("the end must be after the start", assertFailsWith<CommandFailure> { bad.end.getOrThrow().toEndInstant(start, { 0 }, { zone }) }.message)
        assertEquals("unknown kind 'bad'; use strength, weightlifting, walking, running, cycling, swimming, hiit, yoga, other",
            assertFailsWith<CommandFailure> { bad.kind.getOrThrow() }.message)
        val overflow = assertIs<HealthRecordInput.Body.Exercise>(parse(WritableHealthType.EXERCISE, mapOf("minutes" to "9223372036854775807")).body)
        assertFailsWith<ArithmeticException> { overflow.end.getOrThrow() }
    }

    @Test fun keepsIdTrimmingAndItemPrefixesSeparateFromFieldFailures() {
        val input = parse(WritableHealthType.WEIGHT, mapOf("id" to " \t ", "time" to "bad", "kg" to "bad"), "item 2: ")
        assertEquals("item 2: an id is required, so that sending the same record twice updates it instead of adding a copy",
            assertFailsWith<CommandFailure> { input.id.getOrThrow() }.message)
        assertEquals("'bad' isn't a time like 2h, 2026-10-14, 2026-10-14T08:00 or 2026-10-14T08:00+11:00",
            assertFailsWith<UsageException> { input.start.getOrThrow() }.message)
        assertEquals(listOf("Invalid command arguments", "Time format probe failed", "Time format fallback failed", "Time format fallback failed", "Invalid command arguments", "Invalid command arguments"), failures)
    }

    @Test fun keepsOffsetTimesAcceptedByTheTimeBoundary() {
        for (text in listOf("2026-11-01T08:30+11:00", "2026-11-01T08:30:00-04:00", " 2026-11-01T08:30:00.123456+05:45 ")) {
            assertEquals(Instant.ofEpochMilli(Times.since(text, 0, zone, recordInputFailure = {})), SinceTime.parse(text, recordInputFailure = {}).toInstant({ 0 }, { zone }))
        }
    }

    @Test fun resolvesRelativeTimesWhenUsedAndKeepsAbsoluteMillisAndLocalDates() {
        val relative = SinceTime.parse(" 2H ", recordInputFailure = {})
        assertEquals(start.minusSeconds(7200), relative.toInstant({ start.toEpochMilli() }, { zone }))
        assertEquals(start.minusSeconds(7199), relative.toInstant({ start.toEpochMilli() + 1000 }, { zone }))
        assertEquals(start, SinceTime.parse("2026-11-01", recordInputFailure = {}).toInstant({ error("Unexpected clock read") }, { zone }))
        assertEquals(start, SinceTime.parse("2026-11-01T00:00", recordInputFailure = {}).toInstant({ error("Unexpected clock read") }, { zone }))
        assertEquals(start.plusMillis(123), SinceTime.parse("2026-11-01T00:00:00.123456Z", recordInputFailure = {}).toInstant({ 0 }, { zone }))
        assertFailsWith<UsageException> { SinceTime.parse("9223372036854775807h", recordInputFailure = {}) }
        assertFailsWith<UsageException> { SinceTime.parse("9223372036854775808h", recordInputFailure = {}) }
    }

    @Test fun relativeAndLocalTimesBecomeTheInstantsTheyMeantWhenWritten() {
        val now = Instant.parse("2026-11-02T10:00:00Z").toEpochMilli()
        fun resolve(type: WritableHealthType, fields: Map<String, String>) =
            HealthRecordInput.parse(type, fields + ("id" to "entry"), "", failures::add).buildFieldsWithResolvedTimes({ now }) { ZoneId.of("Australia/Melbourne") }

        assertEquals(mapOf("id" to "entry", "kg" to "82", "time" to "2026-11-02T08:00:00Z"), resolve(WritableHealthType.WEIGHT, mapOf("kg" to "82", "time" to "2h")))
        assertEquals("2026-11-02T10:00:00Z", resolve(WritableHealthType.WEIGHT, mapOf("kg" to "82"))["time"])
        assertEquals("2026-11-01T20:30:00Z", resolve(WritableHealthType.WEIGHT, mapOf("kg" to "82", "time" to "2026-11-02T07:30"))["time"])
        val exercise = resolve(WritableHealthType.EXERCISE, mapOf("time" to "3h", "end" to "1h"))
        assertEquals(listOf("2026-11-02T07:00:00Z", "2026-11-02T09:00:00Z"), listOf(exercise["time"], exercise["end"]))
        val meal = resolve(WritableHealthType.NUTRITION, mapOf("kcal" to "5", "time" to "3h", "minutes" to "20"))
        assertEquals(listOf("2026-11-02T07:00:00Z", null, "20"), listOf(meal["time"], meal["end"], meal["minutes"]))
    }

    @Test fun anEndBeforeTheStartIsRefusedWhenTimesAreResolved() {
        val input = parse(WritableHealthType.EXERCISE, mapOf("time" to "1h", "end" to "3h"))
        assertEquals("the end must be after the start", assertFailsWith<CommandFailure> { input.buildFieldsWithResolvedTimes({ start.toEpochMilli() }, { zone }) }.message)
    }
}
