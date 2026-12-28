package app.receptor.broker

import app.receptor.broker.storage.AuditedWrites
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import receptor.core.audit.AuditLog
import receptor.core.audit.MemoryAuditStore

class AuditedWritesTest {
    @Test fun `audit lock covers transaction entry, write and commit`() {
        val audit = AuditLog(MemoryAuditStore()) { 0L }
        val steps = mutableListOf<String>()
        val db = object : AuditedWrites.Transactions {
            override fun <T> transaction(write: () -> T): T {
                assertTrue(Thread.holdsLock(audit))
                steps += "begin"
                val result = write()
                assertTrue(Thread.holdsLock(audit))
                steps += "commit"
                return result
            }
        }
        val result = AuditedWrites(audit, db).transaction {
            assertTrue(Thread.holdsLock(audit))
            steps += "write"
            42
        }
        assertFalse(Thread.holdsLock(audit))
        assertEquals(42, result)
        assertEquals(listOf("begin", "write", "commit"), steps)
    }
}
