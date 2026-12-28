package app.receptor.broker.storage

import receptor.core.audit.AuditLog

class AuditedWrites(private val audit: AuditLog, private val db: Transactions) {
    interface Transactions {
        fun <T> transaction(write: () -> T): T
    }

    fun <T> transaction(write: () -> T): T = synchronized(audit) { db.transaction(write) }
}
