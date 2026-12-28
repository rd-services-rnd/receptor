package receptor.core.cli

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class NotificationInputTest {
    private fun args(vararg values: String) = Args.parse(values.toList(), listOf(Opt("app", "PACKAGE", ""), Opt("all", null, ""), Opt("since", "WHEN", "")))
    private fun id(args: Args) = NotificationInput.parseItem(args) {}.id.getOrThrow()
    private fun durationMs(args: Args) = NotificationInput.parseSnooze(args) {}.durationMs.getOrThrow()
    private fun targets(args: Args): Pair<String, List<String>> = when (val input = NotificationInput.parseDismiss(args) {}.target) {
        NotificationInput.Target.All -> "all" to emptyList()
        is NotificationInput.Target.App -> "app" to listOf(input.packageName)
        is NotificationInput.Target.Ids -> "ids" to input.values.getOrThrow()
    }

    @Test fun keepsMissingIdAndDurationTextsAndRawIds() {
        assertEquals("missing notification id (from 'receptor notif list')", assertFailsWith<UsageException> { id(args()) }.message)
        assertEquals("", id(args("", "extra")))
        assertEquals("missing duration, e.g. 30m", assertFailsWith<UsageException> { durationMs(args("id")) }.message)
        assertEquals(0L, durationMs(args("id", "0")))
        assertEquals(1_800_000L, durationMs(args("id", "30m")))
        assertEquals("'bad' isn't a duration like 30m, 2h or 7d", assertFailsWith<UsageException> { durationMs(args("id", "bad")) }.message)
    }

    @Test fun keepsAllThenAppThenIdsPrecedenceAndDuplicateIds() {
        assertEquals("all" to emptyList(), targets(args("id", "--all", "--app=pkg")))
        assertEquals("app" to listOf(""), targets(args("id", "--app=")))
        assertEquals("ids" to listOf("one", "one", ""), targets(args("one", "one", "")))
        assertEquals("give notification ids, --app PACKAGE or --all", assertFailsWith<UsageException> { targets(args()) }.message)
    }
    @Test fun keepsDescriptionTextAndRecordsDeferredFailures() {
        val events = mutableListOf<String>()
        val snooze = NotificationInput.parseSnooze(args("id", "private"), events::add)
        assertEquals("id", snooze.item.description.id)
        assertEquals("private", snooze.item.description.duration)
        assertEquals(true, snooze.durationMs.isFailure)
        val missing = NotificationInput.parseDismiss(args(), events::add)
        assertEquals(false, missing.hasOnePositional)
        assertEquals(true, (missing.target as NotificationInput.Target.Ids).values.isFailure)
        assertEquals(true, NotificationInput.parseDismiss(args("id", "--all"), events::add).hasOnePositional)
        val listing = NotificationInput.parseList(args("--app=", "--since=private"), events::add)
        assertEquals("", listing.packageName)
        assertEquals(true, listing.since.isFailure)
        assertEquals(listOf("Invalid command arguments", "Invalid command arguments", "Time format probe failed", "Time format fallback failed", "Time format fallback failed", "Invalid command arguments"), events)
    }
}

