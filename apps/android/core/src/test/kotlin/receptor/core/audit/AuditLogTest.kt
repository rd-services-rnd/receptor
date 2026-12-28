package receptor.core.audit

import receptor.core.Clock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AuditLogTest {
    @Test fun chainVerifiesAndDetectsTampering() {
        val store = MemoryAuditStore()
        val log = AuditLog(store, Clock { 42 })
        log.record("system", AuditAction.BROKER_START, "")
        log.record("c1", AuditAction.CMD, "receptor status")
        log.record("owner", AuditAction.CONFIRM, "client Claude", "approved")
        assertTrue(log.verify().ok)
        assertEquals(3, log.verify().entries)
        assertEquals("confirm", log.recent(1).single().action)
        assertEquals(1, log.recent(10, "c1").size)

        store.entries[1] = store.entries[1].copy(detail = "receptor nothing")
        val v = log.verify()
        assertFalse(v.ok)
        assertEquals(2, v.firstBadSeq)
    }

    @Test fun deletionDetected() {
        val store = MemoryAuditStore()
        val log = AuditLog(store, Clock { 1 })
        repeat(3) { log.record("system", AuditAction.TRIGGER_FIRE, "e$it") }
        store.entries.removeAt(1)
        assertEquals(3L, log.verify().firstBadSeq)
    }

    @Test fun runtimeActionsAreStoredUnderTheRuntimePrefix() {
        val log = AuditLog(MemoryAuditStore(), Clock { 1 })
        assertEquals("runtime.exec", log.recordFromRuntime("c1", "exec", "{}", "started").action)
        assertEquals("runtime.risk.on", log.recordFromRuntime("c1", "risk.on", "", "ok").action)
    }

    @Test fun `the store reads a page before a cursor, entries by action, and whether the log reaches back to its start`() {
        val store = MemoryAuditStore()
        val log = AuditLog(store, Clock { 1 })
        assertTrue(log.isFromGenesis())
        repeat(5) { log.record("owner", if (it % 2 == 0) AuditAction.RISK_ON else AuditAction.CMD, "e$it") }
        assertEquals(listOf(5L, 4L), store.listNewestBefore(ActivityCursor.Newest, 2).map { it.seq })
        assertEquals(listOf(3L, 2L), store.listNewestBefore(ActivityCursor.Before(4), 2).map { it.seq })
        assertEquals(listOf(1L, 3L, 5L), store.listWithActions(setOf(AuditAction.RISK_ON.key)).map { it.seq })
        assertTrue(log.isFromGenesis())
        store.entries.removeAt(0)
        assertFalse(log.isFromGenesis())
    }
}
