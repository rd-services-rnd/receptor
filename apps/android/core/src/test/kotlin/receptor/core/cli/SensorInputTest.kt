package receptor.core.cli

import receptor.core.Exit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SensorInputTest {
    private fun args(vararg values: String) = Args.parse(values.toList(), listOf(Opt("rate", "RATE", ""), Opt("duration", "DURATION", "")))
    private fun wanted(args: Args) = SensorInput.parse(args) {}.wanted.getOrThrow()
    private fun rate(args: Args) = SensorInput.parse(args) {}.rate.getOrThrow().name.lowercase()
    private fun durationMs(args: Args) = when (val recording = SensorInput.parse(args) {}.recording.getOrThrow()) {
        SensorInput.Recording.Once -> null
        is SensorInput.Recording.ForDuration -> recording.durationMs
    }

    @Test fun keepsSensorNamesAndMissingNameText() {
        assertEquals("sensor type with spaces", wanted(args("sensor type with spaces", "ignored")))
        assertEquals("missing sensor type", assertFailsWith<UsageException> { wanted(args()) }.message)
    }

    @Test fun keepsRateDefaultCaseAndExactRefusal() {
        assertEquals("normal", rate(args()))
        for (name in listOf("normal", "ui", "game", "fastest")) assertEquals(name, rate(args("--rate=$name")))
        for (name in listOf("", "Normal", " fast ")) {
            val failure = assertFailsWith<CommandFailure> { rate(args("--rate=$name")) }
            assertEquals(Exit.USAGE, failure.code)
            assertEquals("--rate is normal, ui, game or fastest", failure.message)
        }
    }

    @Test fun keepsSingleReadingZeroAndDurationCap() {
        assertEquals(null, durationMs(args()))
        for ((text, expected) in listOf("0" to 0L, "2s" to 2000L, "2h" to 3_600_000L)) {
            assertEquals(expected, durationMs(args("--duration=$text")))
        }
        assertEquals("'bad' isn't a duration like 30m, 2h or 7d", assertFailsWith<UsageException> { durationMs(args("--duration=bad")) }.message)
        assertFailsWith<UsageException> { durationMs(args("--duration=999999999999999999999999999999")) }
    }
    @Test fun keptFailuresRecordOneStableEventPerField() {
        val events = mutableListOf<String>()
        val input = SensorInput.parse(args("--rate=private", "--duration=private"), events::add)
        assertEquals(true, input.wanted.isFailure)
        assertEquals(true, input.rate.isFailure)
        assertEquals(true, input.recording.isFailure)
        assertEquals(List(3) { "Invalid command arguments" }, events)
    }
}

