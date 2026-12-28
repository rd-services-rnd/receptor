package receptor.core.cli.health

import receptor.core.Exit
import receptor.core.cli.CommandFailure
import receptor.core.cli.parseArgument
import receptor.core.cli.SinceTime
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

class HealthRecordInput private constructor(
    val id: Result<String>,
    val start: Result<Start>,
    val body: Body,
    val fields: Map<String, String>,
) {
    sealed interface Start {
        data object Now : Start
        class At(val time: SinceTime) : Start
    }

    sealed interface Body {
        class Weight(val kg: Result<Double>) : Body
        class BodyFat(val percent: Result<Double>) : Body
        class Exercise(val end: Result<End>, val kind: Result<ExerciseKind>, val title: String?, val notes: String?) : Body
        class Nutrition(val end: Result<End>, val nutrients: Result<Nutrients>, val title: String?) : Body
    }

    class Nutrients(val kcal: Double?, val proteinG: Double?, val carbsG: Double?, val fatG: Double?)

    sealed interface End {
        fun toInstant(start: Instant, now: () -> Long, zone: () -> ZoneId): Instant

        fun toEndInstant(start: Instant, now: () -> Long, zone: () -> ZoneId): Instant {
            val end = toInstant(start, now, zone)
            if (!end.isAfter(start)) throw CommandFailure(Exit.USAGE, "the end must be after the start")
            return end
        }

        class At(private val time: SinceTime) : End {
            override fun toInstant(start: Instant, now: () -> Long, zone: () -> ZoneId) = time.toInstant(now, zone)
        }

        class After(private val duration: Duration) : End {
            override fun toInstant(start: Instant, now: () -> Long, zone: () -> ZoneId): Instant = start.plus(duration)
        }
    }

    fun buildFieldsWithResolvedTimes(now: () -> Long, zone: () -> ZoneId): Map<String, String> {
        val startsAt = when (val parsed = start.getOrThrow()) {
            Start.Now -> Instant.ofEpochMilli(now())
            is Start.At -> parsed.time.toInstant(now, zone)
        }
        val end = when (body) {
            is Body.Exercise -> body.end.getOrThrow()
            is Body.Nutrition -> body.end.getOrThrow()
            is Body.Weight, is Body.BodyFat -> null
        }
        val endsAt = (end as? End.At)?.toEndInstant(startsAt, now, zone)
        return fields + listOfNotNull("time" to startsAt.toString(), endsAt?.let { "end" to it.toString() })
    }

    companion object {
        val OPTION_NAMES = listOf("time", "end", "minutes", "kg", "percent", "kind", "title", "notes", "kcal", "protein", "carbs", "fat")

        fun parse(
            type: WritableHealthType,
            fields: Map<String, String>,
            itemPrefix: String,
            recordInputFailure: (String) -> Unit,
        ): HealthRecordInput {
            fun end(defaultMinutes: Long) = parseArgument(recordInputFailure) {
                fields["end"]?.let { End.At(SinceTime.parse(it, recordInputFailure = recordInputFailure)) }
                    ?: End.After(Duration.ofMinutes(fields["minutes"]?.toLongOrNull() ?: defaultMinutes))
            }
            val id = parseArgument(recordInputFailure) {
                fields["id"]?.trim()?.takeIf { it.isNotEmpty() }
                    ?: throw CommandFailure(Exit.USAGE, itemPrefix + "an id is required, so that sending the same record twice updates it instead of adding a copy")
            }
            val start = parseArgument(recordInputFailure) { fields["time"]?.let { Start.At(SinceTime.parse(it, recordInputFailure = recordInputFailure)) } ?: Start.Now }
            val body = when (type) {
                WritableHealthType.WEIGHT -> Body.Weight(parseArgument(recordInputFailure) {
                    number(fields, "kg", 20.0, 400.0) ?: throw CommandFailure(Exit.USAGE, "weight needs kg")
                })
                WritableHealthType.BODY_FAT -> Body.BodyFat(parseArgument(recordInputFailure) {
                    number(fields, "percent", 1.0, 80.0) ?: throw CommandFailure(Exit.USAGE, "body_fat needs percent")
                })
                WritableHealthType.EXERCISE -> Body.Exercise(end(60), parseArgument(recordInputFailure) {
                    ExerciseKind.parse(fields["kind"] ?: "strength")
                }, fields["title"], fields["notes"])
                WritableHealthType.NUTRITION -> Body.Nutrition(end(1), parseArgument(recordInputFailure) {
                    val kcal = number(fields, "kcal", 0.0, 20_000.0)
                    val protein = number(fields, "protein", 0.0, 2_000.0)
                    val carbs = number(fields, "carbs", 0.0, 2_000.0)
                    val fat = number(fields, "fat", 0.0, 2_000.0)
                    if (listOf(kcal, protein, carbs, fat).all { it == null }) throw CommandFailure(Exit.USAGE, "nutrition needs at least one of kcal, protein, carbs, fat")
                    Nutrients(kcal, protein, carbs, fat)
                }, fields["title"])
            }
            return HealthRecordInput(id, start, body, fields)
        }

        private fun number(fields: Map<String, String>, name: String, min: Double, max: Double): Double? = fields[name]?.let {
            val value = it.toDoubleOrNull() ?: throw CommandFailure(Exit.USAGE, "$name needs a number, got '$it'")
            if (!value.isFinite() || value < min || value > max) throw CommandFailure(Exit.USAGE, "$name must be between $min and $max, got $it")
            value
        }
    }
}

enum class WritableHealthType(val key: String) {
    WEIGHT("weight"), BODY_FAT("body_fat"), EXERCISE("exercise"), NUTRITION("nutrition");

    companion object {
        fun parse(name: String): WritableHealthType = entries.firstOrNull { it.key == name }
            ?: throw CommandFailure(Exit.USAGE, "can't write '$name'; writable types: ${entries.joinToString(", ") { it.key }}")
    }
}

enum class ExerciseKind(val key: String) {
    STRENGTH("strength"), WEIGHTLIFTING("weightlifting"), WALKING("walking"), RUNNING("running"), CYCLING("cycling"),
    SWIMMING("swimming"), HIIT("hiit"), YOGA("yoga"), OTHER("other");

    companion object {
        fun parse(name: String): ExerciseKind = entries.firstOrNull { it.key == name }
            ?: throw CommandFailure(Exit.USAGE, "unknown kind '$name'; use ${entries.joinToString(", ") { it.key }}")
    }
}
