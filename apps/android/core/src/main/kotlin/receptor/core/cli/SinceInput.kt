package receptor.core.cli

import java.time.ZoneId

sealed interface SinceInput {
    fun toEpochMillis(defaultTime: () -> Long, now: () -> Long, zone: () -> ZoneId): Long

    data object Default : SinceInput {
        override fun toEpochMillis(defaultTime: () -> Long, now: () -> Long, zone: () -> ZoneId) = defaultTime()
    }

    class At(private val time: SinceTime) : SinceInput {
        override fun toEpochMillis(defaultTime: () -> Long, now: () -> Long, zone: () -> ZoneId) = time.toInstant(now, zone).toEpochMilli()
    }

    companion object {
        fun parse(args: Args, recordInputFailure: (String) -> Unit): Result<SinceInput> = parseArgument(recordInputFailure) {
            args.opt("since")?.let { At(SinceTime.parse(it, recordInputFailure = recordInputFailure)) } ?: Default
        }
    }
}
