package receptor.core.wire

import receptor.core.Clock
import receptor.core.ReceptorJson
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class HeartbeatLogTest {
    private var nowMs = 1_000L
    private val log = HeartbeatLog(Clock { nowMs })
    private val report = RuntimeHeartbeat.parse(ReceptorJson.parseToJsonElement("""{"instance":"abc234","running":true}""").jsonObject)

    @Test fun `nothing has been heard until a report is recorded`() {
        assertNull(log.lastReport)
        assertNull(log.findReportAgoMs())
    }

    @Test fun `a recorded report is returned with the time since it arrived`() {
        log.record(report)
        nowMs += 4_000
        assertEquals(report, log.lastReport)
        assertEquals(4_000L, log.findReportAgoMs())
    }

    @Test fun `forgetting clears the report and restarts the wait for the next one`() {
        log.record(report)
        nowMs += 600_000
        log.forget()
        nowMs += 2_000
        assertNull(log.lastReport)
        assertNull(log.findReportAgoMs())
        assertEquals(2_000L, log.expectedReportForMs())
    }

    @Test fun `asking for a report waits for a new one and ignores the one already heard`() = runTest {
        log.record(report)
        val answer = async { log.findReportAfter(ask = {}, waitMs = 5_000) { true } }
        runCurrent()
        assertFalse(answer.isCompleted)
        val next = RuntimeHeartbeat.parse(ReceptorJson.parseToJsonElement("""{"instance":"abc234","running":true}""").jsonObject)
        log.record(next)
        assertEquals(next, answer.await())
    }

    @Test fun `a report that is not the answer keeps the wait going until the limit`() = runTest {
        val answer = async { log.findReportAfter(ask = { log.record(report) }, waitMs = 5_000) { it.instance != "abc234" } }
        assertNull(answer.await())
        assertEquals(5_000L, testScheduler.currentTime)
    }

    @Test fun `asking the service to start restarts the wait but keeps the old report`() {
        log.record(report)
        nowMs += 600_000
        assertEquals(600_000L, log.expectedReportForMs())
        log.expectReportFromNow()
        nowMs += 500
        assertEquals(500L, log.expectedReportForMs())
        assertEquals(report, log.lastReport)
        assertEquals(600_500L, log.findReportAgoMs())
    }
}
