package receptor.core.wire

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HostedGiveUpTest {
    private val request = "AbCdEfGhIjKlMnOpQrSt_-"
    private val ask = HostedGiveUpAsk(request, 1_000)

    @Test fun `a report needs a time and a known result, and keeps only a well-formed request`() {
        assertEquals(HostedGiveUpReport(5, request, HostedGiveUpReport.Result.DONE), HostedGiveUpReport.parse("5", request, "done"))
        assertEquals(HostedGiveUpReport(5, null, HostedGiveUpReport.Result.FAILED), HostedGiveUpReport.parse("5", "short", "failed"))
        assertNull(HostedGiveUpReport.parse(null, request, "done"))
        assertNull(HostedGiveUpReport.parse("soon", request, "done"))
        assertNull(HostedGiveUpReport.parse("5", request, "DONE"))
        assertNull(HostedGiveUpReport.parseRequest("$request!"))
    }

    @Test fun `the owner's request, when done, is the owner's give-up`() {
        val done = HostedGiveUpReport(7, request, HostedGiveUpReport.Result.DONE)
        assertEquals(HostedGiveUpDecision.OwnerGaveUp(7), HostedGiveUpDecision.decide(done, ask, null))
    }

    @Test fun `a give-up the owner didn't ask for is recorded as not the owner's`() {
        val agent = HostedGiveUpReport(7, null, HostedGiveUpReport.Result.DONE)
        assertEquals(HostedGiveUpDecision.GivenUpWithoutOwner(7), HostedGiveUpDecision.decide(agent, null, null))
        assertEquals(HostedGiveUpDecision.GivenUpWithoutOwner(7), HostedGiveUpDecision.decide(agent, ask, null))
        val forged = HostedGiveUpReport(7, "ZZZZZZZZZZZZZZZZZZZZZZ", HostedGiveUpReport.Result.DONE)
        assertEquals(HostedGiveUpDecision.GivenUpWithoutOwner(7), HostedGiveUpDecision.decide(forged, ask, null))
    }

    @Test fun `a failed owner give-up ends the request so the owner can try again`() {
        val failed = HostedGiveUpReport(7, request, HostedGiveUpReport.Result.FAILED)
        assertEquals(HostedGiveUpDecision.OwnerGiveUpFailed(7), HostedGiveUpDecision.decide(failed, ask, null))
        assertEquals(HostedGiveUpDecision.Seen(7), HostedGiveUpDecision.decide(failed, null, null))
    }

    @Test fun `a report already seen changes nothing`() {
        val done = HostedGiveUpReport(7, request, HostedGiveUpReport.Result.DONE)
        assertEquals(HostedGiveUpDecision.Unchanged, HostedGiveUpDecision.decide(done, ask, 7))
        assertEquals(HostedGiveUpDecision.Unchanged, HostedGiveUpDecision.decide(null, ask, null))
    }

    @Test fun `a heartbeat carries the report in three fields`() {
        val parsed = RuntimeHeartbeat.parse(receptor.core.ReceptorJson.parseToJsonElement(
            """{"hosted_give_up_at":"9","hosted_give_up_request":"$request","hosted_give_up_result":"done"}""",
        ) as kotlinx.serialization.json.JsonObject)
        assertEquals(HostedGiveUpReport(9, request, HostedGiveUpReport.Result.DONE), parsed.hostedGiveUp)
    }

    @Test fun `the owner's request is pending only for a limited wait`() {
        assertEquals(true, HostedGiveUpDecision.isPending(ask, 1_000))
        assertEquals(true, HostedGiveUpDecision.isPending(ask, 1_000 + HostedGiveUpDecision.PENDING_LIMIT_MS - 1))
        assertEquals(false, HostedGiveUpDecision.isPending(ask, 1_000 + HostedGiveUpDecision.PENDING_LIMIT_MS))
        assertEquals(false, HostedGiveUpDecision.isPending(null, 1_000))
    }

    @Test fun `a late report of the owner's request is still the owner's`() {
        val late = HostedGiveUpReport(1_000 + HostedGiveUpDecision.PENDING_LIMIT_MS * 3, request, HostedGiveUpReport.Result.DONE)
        assertEquals(HostedGiveUpDecision.OwnerGaveUp(late.atMs), HostedGiveUpDecision.decide(late, ask, null))
    }

    @Test fun `the stored ask keeps its request and time, and a malformed one reads as absent`() {
        assertEquals(ask, HostedGiveUpAsk.parse(ask.toStored()))
        for (bad in listOf(null, "", request, "$request soon", "short 5", "$request 5 6")) assertNull(HostedGiveUpAsk.parse(bad), bad)
    }

    @Test fun `the Shell forgets a report once Receptor has seen it`() {
        val done = HostedGiveUpReport(7, request, HostedGiveUpReport.Result.DONE)
        assertEquals(true, done.isSeenBy(7))
        assertEquals(false, done.isSeenBy(6))
        assertEquals(false, done.isSeenBy(null))
    }

    @Test fun `the Shell's stored report keeps its time, result and request`() {
        for (report in listOf(HostedGiveUpReport(7, request, HostedGiveUpReport.Result.DONE), HostedGiveUpReport(8, null, HostedGiveUpReport.Result.FAILED))) {
            assertEquals(report, HostedGiveUpReport.parseStored(report.toStored()))
        }
        for (bad in listOf(null, "", "7", "7 maybe", "soon done", "7 done short", "7 done $request extra")) assertNull(HostedGiveUpReport.parseStored(bad), bad)
    }
}
