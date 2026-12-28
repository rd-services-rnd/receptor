package receptor.core.wire

import kotlin.test.Test
import kotlin.test.assertEquals

class BrokerRequestWireTest {
    @Test fun theGrantRequestsTheShellSendsKeepTheirWireJson() {
        assertEquals("""{"connection_grant":"rg_x","lifetime_ms":"90000"}""", BrokerRequest.CreateGrant("rg_x", 90_000).toWire().toString())
        assertEquals("""{"grant":"rc_x","lifetime_ms":"90000"}""", BrokerRequest.ExtendGrant("rc_x", 90_000).toWire().toString())
        assertEquals("""{"grant":"rc_x"}""", BrokerRequest.EndGrant("rc_x").toWire().toString())
    }

    @Test fun theTriggerRequestsTheShellSendsKeepTheirWireJson() {
        assertEquals("""{"timeout_ms":"50000"}""", BrokerRequest.NextTrigger(BrokerRequest.NextTrigger.DEFAULT_TIMEOUT_MS).toWire().toString())
        assertEquals("""{"run_id":"run-1","detail":"job 7","outcome":"ok"}""", BrokerRequest.TriggerResult("run-1", "job 7", "ok").toWire().toString())
        assertEquals("""{"run_id":"run-1","outcome":"error"}""", BrokerRequest.TriggerResult("run-1", null, "error").toWire().toString())
    }

    @Test fun eachRequestTheShellBuildsParsesBackToTheSameValues() {
        val create = BrokerRequest.parse(BrokerMethod.GRANT_CREATE.key, BrokerRequest.CreateGrant("rg_x", 90_000).toWire()) as BrokerRequest.CreateGrant
        assertEquals(listOf("rg_x", 90_000L), listOf(create.connectionGrant, create.lifetimeMs))
        val extend = BrokerRequest.parse(BrokerMethod.GRANT_EXTEND.key, BrokerRequest.ExtendGrant("rc_x", 90_000).toWire()) as BrokerRequest.ExtendGrant
        assertEquals(listOf("rc_x", 90_000L), listOf(extend.grant, extend.lifetimeMs))
        val end = BrokerRequest.parse(BrokerMethod.GRANT_END.key, BrokerRequest.EndGrant("rc_x").toWire()) as BrokerRequest.EndGrant
        assertEquals("rc_x", end.grant)
        val next = BrokerRequest.parse(BrokerMethod.TRIGGER_NEXT.key, BrokerRequest.NextTrigger(30_000).toWire()) as BrokerRequest.NextTrigger
        assertEquals(30_000L, next.timeoutMs)
        val result = BrokerRequest.parse(BrokerMethod.TRIGGER_RESULT.key, BrokerRequest.TriggerResult("run-1", "job 7", "ok").toWire()) as BrokerRequest.TriggerResult
        assertEquals(listOf("run-1", "job 7", "ok"), listOf(result.runId, result.detail, result.outcome))
    }
}
