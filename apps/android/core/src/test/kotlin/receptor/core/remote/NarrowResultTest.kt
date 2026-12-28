package receptor.core.remote

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.audit.AuditAction
import receptor.core.audit.SyncShare
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class NarrowResultTest {
    @Test fun `the phone answers applied or refused, and the answer crosses the wire unchanged`() {
        assertEquals(listOf("applied", "refused"), NarrowResult.entries.map { it.wireName })
        for (result in NarrowResult.entries) assertEquals(result, NarrowResult.parseWire(result.toWire()))
        assertEquals(JsonObject(mapOf("result" to JsonPrimitive("applied"))), NarrowResult.APPLIED.toWire())
        for (bad in listOf(JsonObject(emptyMap()), JsonObject(mapOf("result" to JsonPrimitive("done"))), JsonObject(mapOf("result" to JsonPrimitive(1))))) {
            assertFailsWith<IllegalArgumentException>(bad.toString()) { NarrowResult.parseWire(bad) }
        }
    }

    @Test fun `each narrowing is recorded under its own remote action, which the dashboard sees with its detail`() {
        assertEquals(listOf(AuditAction.REMOTE_PAUSE, AuditAction.REMOTE_REVOKE, AuditAction.REMOTE_DISCONNECT_ALL, AuditAction.REMOTE_PAUSE_AGENT, AuditAction.SIGNIN_ENDED), RemoteNarrowing.Kind.entries.map { it.auditAction })
        for (kind in RemoteNarrowing.Kind.entries) assertEquals(SyncShare.DETAIL, SyncShare.find(kind.auditAction.key), kind.name)
        assertEquals("no such connection", RemoteNarrowing.NO_SUCH_CONNECTION_OUTCOME)
    }
}
