package receptor.core.cli

import receptor.core.Exit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class PlaceInputTest {
    private fun args(vararg values: String) = Args.parse(values.toList(), listOf("lat", "lon", "radius", "every").map { Opt(it, "VALUE", "") } + Opt("off", null, ""))
    private fun fence(args: Args) = PlaceInput.parseFence(args) {}.getOrThrow()
    private fun everyMs(args: Args): Long? = when (val input = PlaceInput.parseTracking(args) {}) {
        PlaceInput.Tracking.Off -> null
        is PlaceInput.Tracking.Every -> input.intervalMs.getOrThrow()
    }

    @Test fun keepsFenceDefaultsClampsAndCoordinateLimits() {
        val fallback = fence(args("", "--lat=90", "--lon=-180"))
        assertEquals(listOf("", 90.0, -180.0, 150.0), listOf(fallback.name, fallback.lat, fallback.lon, fallback.radiusM))
        val minimum = fence(args("Home", "--lat=1", "--lon=2", "--radius=5"))
        assertEquals(listOf("Home", 1.0, 2.0, 50.0), listOf(minimum.name, minimum.lat, minimum.lon, minimum.radiusM))
    }

    @Test fun rejectsInvalidCoordinatesAndRadii() {
        for (value in listOf("NaN", "Infinity", "-Infinity", "181", "-181", "bad")) {
            assertFailsWith<CommandFailure> { fence(args("Home", "--lat=0", "--lon=$value")) }
        }
        for (value in listOf("NaN", "Infinity", "-91", "91")) {
            assertFailsWith<CommandFailure> { fence(args("Home", "--lat=$value", "--lon=0")) }
        }
        for (value in listOf("NaN", "Infinity", "0", "-5", "bad")) {
            assertFailsWith<CommandFailure> { fence(args("Home", "--lat=0", "--lon=0", "--radius=$value")) }
        }
    }

    @Test fun keepsMissingNameThenLatitudeThenLongitudeErrors() {
        assertEquals("missing a name for the place", assertFailsWith<UsageException> { fence(args()) }.message)
        for ((values, message) in listOf(
            arrayOf("Home") to "--lat is required (a number)",
            arrayOf("Home", "--lat=bad", "--lon=bad") to "--lat is required (a number)",
            arrayOf("Home", "--lat=1", "--lon=bad") to "--lon is required (a number)",
        )) {
            val failure = assertFailsWith<CommandFailure> { fence(args(*values)) }
            assertEquals(Exit.USAGE, failure.code)
            assertEquals(message, failure.message)
        }
    }

    @Test fun keepsTrackingOffPrecedenceDefaultAndMinimum() {
        assertEquals(null, everyMs(args("--off", "--every=bad")))
        assertEquals(900_000L, everyMs(args()))
        assertEquals(60_000L, everyMs(args("--every=0")))
        assertEquals(7_200_000L, everyMs(args("--every=2h")))
        assertEquals("'bad' isn't a duration like 30m, 2h or 7d", assertFailsWith<UsageException> { everyMs(args("--every=bad")) }.message)
    }
    @Test fun keptFailuresRecordStableEventsAndOffSkipsInvalidInterval() {
        val events = mutableListOf<String>()
        assertTrue(PlaceInput.parseFence(args("Home", "--lat=private"), events::add).isFailure)
        val tracking = PlaceInput.parseTracking(args("--every=private"), events::add) as PlaceInput.Tracking.Every
        assertTrue(tracking.intervalMs.isFailure)
        assertEquals(PlaceInput.Tracking.Off, PlaceInput.parseTracking(args("--off", "--every=private"), events::add))
        assertEquals(List(2) { "Invalid command arguments" }, events)
        assertEquals("missing place name", assertFailsWith<UsageException> { PlaceInput.parseRemove(args()) {}.getOrThrow() }.message)
    }
}

