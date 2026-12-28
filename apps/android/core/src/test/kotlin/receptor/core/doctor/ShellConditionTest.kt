package receptor.core.doctor

import kotlin.test.Test
import kotlin.test.assertEquals

class ShellConditionTest {
    private val stale = ShellReport.STALE_AFTER_MS
    private val received = ShellReport.Received(isRunning = true, lastReportAgoMs = 30_000)

    private fun build(
        report: ShellReport = received,
        expectedReportForMs: Long = stale * 10,
        isPaused: Boolean = false,
        startError: String? = null,
    ) = ShellCondition.build(isPaused, startError, report, expectedReportForMs)

    @Test fun `a recent report from a running service is reporting`() {
        assertEquals(ShellCondition.Reporting(30_000), build())
    }

    @Test fun `a report just under the stale limit is still reporting and one at the limit is silent`() {
        assertEquals(ShellCondition.Reporting(stale - 1), build(ShellReport.Received(true, stale - 1)))
        assertEquals(ShellCondition.Silent(stale), build(ShellReport.Received(true, stale)))
    }

    @Test fun `a recent report from a service that is not running is not running`() {
        assertEquals(ShellCondition.NotRunning(1_000), build(ShellReport.Received(false, 1_000)))
    }

    @Test fun `no report is starting until a report has been expected for the stale limit`() {
        assertEquals(ShellCondition.Starting, build(ShellReport.None, expectedReportForMs = stale - 1))
        assertEquals(ShellCondition.Silent(null), build(ShellReport.None, expectedReportForMs = stale))
    }

    @Test fun `an old report right after the service was asked to start is starting, not silent`() {
        val old = ShellReport.Received(true, stale * 5)
        assertEquals(ShellCondition.Starting, build(old, expectedReportForMs = 2_000))
        assertEquals(ShellCondition.Silent(stale * 5), build(old, expectedReportForMs = stale))
    }

    @Test fun `a paused Receptor is paused whatever the service last said`() {
        assertEquals(ShellCondition.Paused, build(ShellReport.None, isPaused = true, startError = "port in use"))
        assertEquals(ShellCondition.Paused, build(ShellReport.Received(true, stale * 5), isPaused = true))
    }

    @Test fun `a start error beats silence and an old report`() {
        assertEquals(ShellCondition.StartFailed("port in use"), build(ShellReport.None, expectedReportForMs = stale, startError = "port in use"))
        assertEquals(ShellCondition.StartFailed("port in use"), build(startError = "port in use"))
    }
}
