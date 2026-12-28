package receptor.core.wire

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.Clock
import receptor.core.Ids
import receptor.core.auth.CallGrants
import receptor.core.events.Webhooks
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxSlot
import receptor.core.net.SitePattern
import receptor.core.net.SitePatternResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class TriggerRunTest {
    private val connectionGrant = "rg_connection"
    private val secret = "whsec_MfKQ9r8GKYqrTwjUPD8ILPZIo2LaLaSw"
    private val event = buildJsonObject { put("type", "sms.received"); put("from", "+61400000000") }
    private val ids = Ids({ it.fill(7) }, { 0 })
    private val clock = Clock { 1_700_000_000_000 }
    private val grants = CallGrants(clock, ids)
    private val front = buildFrontInstance("runtime1")

    private fun create(action: String, secret: String? = this.secret) =
        TriggerRun.create("r1", "t1", "morning", action, "~/bin/run.sh", 600, secret, event, connectionGrant, front, SandboxAssignment(SandboxSlot.OFFLINE1, SANDBOX_UID, "a1"), grants, ids, clock)

    @Test fun aScriptRunCarriesACallGrantAndNeverTheConnectionGrant() {
        val run = assertIs<TriggerRun.Script>(create("run"))
        val json = run.toJson().toString()
        assertFalse(json.contains(connectionGrant))
        assertFalse(json.contains(secret.removePrefix("whsec_")))
        assertEquals(connectionGrant, grants.findConnectionGrant(run.callGrant))
    }

    @Test fun aScriptRunRunsInItsAgentsSandboxAndItsGrantWorksOnlyThere() {
        val run = assertIs<TriggerRun.Script>(create("run"))
        assertEquals(SandboxSlot.OFFLINE1, assertIs<TriggerRun.Script>(TriggerRun.parse(run.toJson())).slot)
        assertEquals(CallGrants.Resolution.Ended, grants.resolve(run.callGrant, front))
        assertEquals(CallGrants.Resolution.Active(connectionGrant, "a1"), grants.resolve(run.callGrant, buildSandboxInstance(SandboxSlot.OFFLINE1, "sandbox1")))
    }

    @Test fun aScriptRunWithoutASandboxIsRefused() {
        assertFailsWith<IllegalArgumentException> {
            TriggerRun.create("r1", "t1", "morning", "run", "~/bin/run.sh", 600, secret, event, connectionGrant, front, null, grants, ids, clock)
        }
    }

    @Test fun aWebhookRunCarriesASignedDeliveryAndNeverTheSecret() {
        val run = assertIs<TriggerRun.Webhook>(create("webhook"))
        val json = run.toJson().toString()
        assertFalse(json.contains(secret.removePrefix("whsec_")))
        assertFalse(json.contains(connectionGrant))
        val d = assertIs<TriggerRun.Webhook>(TriggerRun.parse(run.toJson())).delivery
        assertEquals(Webhooks.sign(secret, d.id, d.timestampSeconds, d.body), d.signature)
        assertEquals(1_700_000_000L, d.timestampSeconds)
        assertTrue(d.body.contains("\"type\":\"sms.received\""))
        assertTrue(d.body.contains("\"timestamp\":\"2023-11-14T22:13:20Z\""))
    }

    @Test fun aRunThatCannotBePreparedIsRefused() {
        assertFailsWith<IllegalArgumentException> { create("webhook", secret = null) }
        assertFailsWith<IllegalArgumentException> { create("strange") }
    }

    @Test fun runsSurviveTheWire() {
        val script = assertIs<TriggerRun.Script>(create("run"))
        val s = assertIs<TriggerRun.Script>(TriggerRun.parse(script.toJson()))
        assertEquals(listOf("r1", "t1", "morning", "~/bin/run.sh", script.callGrant), listOf(s.id, s.triggerId, s.name, s.command, s.callGrant))
        assertEquals(600, s.timeoutS)
        assertEquals(event, s.event)
        val webhook = assertIs<TriggerRun.Webhook>(create("webhook"))
        val w = assertIs<TriggerRun.Webhook>(TriggerRun.parse(webhook.toJson()))
        assertEquals("~/bin/run.sh", w.url)
        assertEquals(webhook.delivery, w.delivery)
    }

    @Test fun aRunWithoutItsFieldsIsRefused() {
        val json = create("run").toJson()
        assertFailsWith<IllegalArgumentException> { TriggerRun.parse(JsonObject(json - "call_grant")) }
        assertFailsWith<IllegalArgumentException> { TriggerRun.parse(JsonObject(json + ("slot" to JsonPrimitive("offline9")))) }
        assertFailsWith<IllegalArgumentException> { TriggerRun.parse(JsonObject(json + ("timeout_s" to JsonPrimitive(0)))) }
        assertFailsWith<IllegalArgumentException> { TriggerRun.parse(JsonObject(json + ("action" to JsonPrimitive("strange")))) }
        assertFailsWith<IllegalArgumentException> { TriggerRun.parse(JsonObject(create("webhook").toJson() - "webhook_signature")) }
    }

    @Test fun aRunWithFieldsOfTheWrongKindIsRefused() {
        val script = create("run").toJson()
        assertFailsWith<IllegalArgumentException> { TriggerRun.parse(JsonObject(script + ("call_grant" to JsonPrimitive(7)))) }
        assertFailsWith<IllegalArgumentException> { TriggerRun.parse(JsonObject(script + ("call_grant" to kotlinx.serialization.json.JsonNull))) }
        assertFailsWith<IllegalArgumentException> { TriggerRun.parse(JsonObject(script + ("timeout_s" to JsonPrimitive("600")))) }
        assertFailsWith<IllegalArgumentException> { TriggerRun.parse(JsonObject(script + ("timeout_s" to JsonPrimitive(Int.MAX_VALUE + 1L)))) }
        val webhook = create("webhook").toJson()
        assertFailsWith<IllegalArgumentException> { TriggerRun.parse(JsonObject(webhook + ("webhook_timestamp" to JsonPrimitive("1700000000")))) }
    }

    @Test fun aWebhookCarriesTheAllowedSiteItMatched() {
        val site = assertIs<SitePatternResult.Valid>(SitePattern.parse("nas.local:8443")).pattern
        val run = TriggerRun.create("r1", "t1", "morning", "webhook", "https://nas.local:8443/in", 600, secret, event, connectionGrant, front, null, grants, ids, clock, site)
        assertEquals(site, assertIs<TriggerRun.Webhook>(TriggerRun.parse(run.toJson())).allowedSite)
        assertEquals(null, assertIs<TriggerRun.Webhook>(TriggerRun.parse(create("webhook").toJson())).allowedSite)
    }
}
