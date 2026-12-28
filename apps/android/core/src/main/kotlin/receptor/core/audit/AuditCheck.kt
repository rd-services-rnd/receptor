package receptor.core.audit

import receptor.core.Clock

class AuditCheck(
    private val verify: () -> AuditLog.Verification,
    private val clock: Clock,
    private val store: (String) -> Unit,
) {
    fun verifyAndStore(): AuditLog.Verification {
        val verification = verify()
        val stored = if (verification.ok) "ok ${verification.entries} ${clock.now()}" else "${LogAlteration.STORED_PREFIX} ${verification.firstBadSeq}"
        store(stored)
        return verification
    }
}
