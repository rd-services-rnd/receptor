package receptor.core.apps

import kotlinx.coroutines.test.runTest
import receptor.core.Exit
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import receptor.core.items.ReadHarness
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UsageSummaryTest {
    private class Record : UsageRecord {
        var hasAccess = true
        var events = listOf<UsageEvent>()
        var asked = 0L to 0L
        override fun requireAccess() { if (!hasAccess) throw Reasons.fail(Reason.ABILITY_OFF, "Usage is off.", "Ask.") }
        override fun listEvents(fromMs: Long, untilMs: Long): List<UsageEvent> {
            asked = fromMs to untilMs
            return events.filter { it.atMs in fromMs..untilMs }
        }

        override fun toAppKind(packageName: String) = UsageAppKind.APP
        override fun toAppName(packageName: String) = "App $packageName"
    }

    private val record = Record()
    private val phone = ReadHarness(NOW_MS, listOf(UsageSummary({ record }) { ZoneOffset.UTC }))

    private fun buildBusyRecord(): List<UsageEvent> = (0 until NOW_MS step USE_EVERY_MS).flatMap { atMs ->
        val app = "example.app${atMs / USE_EVERY_MS % 9}"
        listOf(
            UsageEvent(atMs, UsageEventKind.SCREEN_ON),
            UsageEvent(atMs + 1, UsageEventKind.UNLOCKED),
            UsageEvent(atMs + 2, UsageEventKind.APP_OPENED, app),
            UsageEvent(atMs + USE_MS, UsageEventKind.APP_LEFT, app),
            UsageEvent(atMs + USE_MS + 1, UsageEventKind.SCREEN_OFF),
            UsageEvent(atMs + USE_MS + 2, UsageEventKind.LOCKED),
        )
    }

    @Test fun `the last seven days come one row each, in the order the protocol lists`() = runTest {
        record.events = buildBusyRecord()

        assertEquals(Exit.OK, phone.run("usage", "summary"))

        assertEquals(7, phone.rows.size)
        assertEquals("\"1970-01-04\"", phone.rows.first()["day"].toString())
        assertEquals(listOf("true", "false"), phone.rows.takeLast(2).map { it["complete"].toString() })
        assertEquals(ReadHarness.listPinnedFields("usage summary"), phone.rows.first().keys.toList())
        assertEquals(NOW_MS - NOW_MS % DAY_MS - 7 * DAY_MS to NOW_MS, record.asked)
    }

    @Test fun `a busy day of thousands of events fits in two kilobytes`() = runTest {
        record.events = buildBusyRecord()
        assertTrue(record.events.count { it.atMs < DAY_MS } > 2_800)

        phone.run("usage", "summary")

        assertTrue(phone.rows.all { it.toString().length < 2_000 })
        assertFalse("example.app" in phone.rows.map { it - "opened_first" }.toString())
    }

    @Test fun `the answer says what it counts, and where the record starts`() = runTest {
        record.events = buildBusyRecord().filter { it.atMs > NOW_MS - 2 * DAY_MS }

        phone.run("usage", "summary")

        assertContains(phone.error, "A quick check is an unlock where the screen went off or locked within a minute.")
        assertContains(phone.error, "Android has no record before 1970-01-08.")
        phone.run("usage", "summary", "--since", "1970-01-09")
        assertFalse("Android has no record" in phone.error)
    }

    @Test fun `nothing recorded is said plainly, never as a day of zeros`() = runTest {
        assertEquals(Exit.OK, phone.runAsText("usage", "summary"))
        assertEquals("(no app use recorded since 1970-01-04)", phone.output.trim())
        assertEquals("", phone.error)
    }

    @Test fun `missing access is refused before anything is read`() = runTest {
        record.hasAccess = false
        assertEquals(Exit.DENIED, phone.run("usage", "summary", "--since", "bad"))
        assertEquals(0L to 0L, record.asked)
    }

    private companion object {
        const val DAY_MS = 86_400_000L
        const val NOW_MS = 9 * DAY_MS + 12 * 3_600_000L
        const val USE_EVERY_MS = 180_000L
        const val USE_MS = 40_000L
    }
}
