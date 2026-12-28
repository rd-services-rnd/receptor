package receptor.core.cli

import receptor.core.Exit
import receptor.core.prefs.StoredTracking

object PlaceInput {
    class Fence(val name: String, val lat: Double, val lon: Double, val radiusM: Double)

    sealed interface Tracking {
        data object Off : Tracking
        class Every(val intervalMs: Result<Long>) : Tracking
    }

    private const val DEFAULT_RADIUS_M = 150.0
    private const val MIN_RADIUS_M = 50.0
    private const val DEFAULT_INTERVAL_MS = 900_000L

    fun parseFence(args: Args, recordInputFailure: (String) -> Unit): Result<Fence> = parseArgument(recordInputFailure) {
        val name = args.positional(0, "a name for the place")
        fun num(key: String) = args.opt(key)?.toDoubleOrNull() ?: throw CommandFailure(Exit.USAGE, "--$key is required (a number)")
        val lat = num("lat")
        if (lat !in -90.0..90.0) throw CommandFailure(Exit.USAGE, "--lat must be between -90 and 90")
        val lon = num("lon")
        if (lon !in -180.0..180.0) throw CommandFailure(Exit.USAGE, "--lon must be between -180 and 180")
        val radiusM = args.opt("radius")?.let { raw ->
            raw.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }
                ?: throw CommandFailure(Exit.USAGE, "--radius must be a positive number")
        } ?: DEFAULT_RADIUS_M
        Fence(name, lat, lon, radiusM.coerceAtLeast(MIN_RADIUS_M))
    }

    fun parseRemove(args: Args, recordInputFailure: (String) -> Unit): Result<String> =
        parseArgument(recordInputFailure) { args.positional(0, "place name") }

    fun parseTracking(args: Args, recordInputFailure: (String) -> Unit): Tracking =
        if (args.flag("off")) Tracking.Off else Tracking.Every(parseArgument(recordInputFailure) {
            (args.opt("every")?.let(Times::duration) ?: DEFAULT_INTERVAL_MS).coerceAtLeast(StoredTracking.MIN_INTERVAL_MS)
        })
}
