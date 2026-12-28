package receptor.core.cli.health

import receptor.core.Exit
import receptor.core.cli.Args
import receptor.core.cli.CommandFailure
import receptor.core.cli.parseArgument
import receptor.core.cli.SinceTime
import java.time.ZoneId

sealed interface HealthQueryInput {
    class Read(val name: String, val type: Result<ReadType>, val since: Result<SinceTime>) : HealthQueryInput
    class Delete(val name: String, val type: Result<WritableHealthType>, val target: DeleteTarget, val idCount: Int) : HealthQueryInput

    class ReadType private constructor(val name: String) {
        companion object {
            fun parse(name: String, types: Set<String>): ReadType {
                if (name !in types) throw CommandFailure(Exit.USAGE, "unknown type '$name'; see 'receptor health types'")
                return ReadType(name)
            }
        }
    }

    sealed interface DeleteTarget {
        class Ids(val values: List<String>) : DeleteTarget
        class Range(val from: Result<SinceTime>, val until: Result<Until>) : DeleteTarget
    }

    sealed interface Until {
        fun toEpochMillis(now: () -> Long, zone: () -> ZoneId): Long

        data object Unbounded : Until {
            override fun toEpochMillis(now: () -> Long, zone: () -> ZoneId) = Long.MAX_VALUE
        }

        class At(private val time: SinceTime, private val extraMs: Long) : Until {
            override fun toEpochMillis(now: () -> Long, zone: () -> ZoneId) = time.toInstant(now, zone).toEpochMilli() + extraMs
        }
    }

    companion object {
        private const val DAY_MS = 86_400_000L

        fun parseRead(args: Args, types: Set<String>, recordInputFailure: (String) -> Unit) = Read(
            args.positionals.firstOrNull().orEmpty(),
            parseArgument(recordInputFailure) { ReadType.parse(args.positional(0, "record type (see 'receptor health types')"), types) },
            parseArgument(recordInputFailure) { args.opt("since")?.let { SinceTime.parse(it, recordInputFailure) } ?: SinceTime.Ago(DAY_MS) },
        )

        fun parseDelete(args: Args, recordInputFailure: (String) -> Unit): Delete {
            val ids = args.all("id")
            return Delete(
                args.positionals.firstOrNull().orEmpty(),
                parseArgument(recordInputFailure) { WritableHealthType.parse(args.positional(0, "record type")) },
                if (ids.isNotEmpty()) DeleteTarget.Ids(ids) else DeleteTarget.Range(
                    parseArgument(recordInputFailure) {
                        val since = args.opt("since") ?: throw CommandFailure(Exit.USAGE, "give --id (repeatable) or --since and --until")
                        SinceTime.parse(since, recordInputFailure = recordInputFailure)
                    },
                    parseArgument(recordInputFailure) {
                        args.opt("until")?.let { Until.At(SinceTime.parse(it, recordInputFailure = recordInputFailure), if (it.length == 10) DAY_MS else 0) } ?: Until.Unbounded
                    },
                ),
                ids.size,
            )
        }
    }
}
