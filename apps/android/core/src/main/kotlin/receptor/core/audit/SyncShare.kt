package receptor.core.audit

enum class SyncShare(val actions: Set<AuditAction>) {
    ACTION_AND_TIME(
        setOf(
            AuditAction.APP_PIN_SAVED, AuditAction.APP_PIN_FORGOTTEN, AuditAction.APP_PIN_NO_PAD, AuditAction.APP_PIN_USED,
            AuditAction.UNLOCK_PIN_SAVED, AuditAction.UNLOCK_PIN_FORGOTTEN, AuditAction.UNLOCK_FAILED, AuditAction.UNLOCK_ASKED,
            AuditAction.UNLOCK_SWIPE, AuditAction.UNLOCK_NO_PAD,
            AuditAction.APP_PIN_MOVED, AuditAction.UNLOCK_PIN_MOVED,
        ),
    ),
    DETAIL(
        setOf(
            AuditAction.MODE_SET,
            AuditAction.RISK_ON, AuditAction.RISK_OFF, AuditAction.RISK_USED,
            AuditAction.ASKING_ON, AuditAction.ASKING_OFF, AuditAction.APP_ALLOW, AuditAction.APP_ACCESS, AuditAction.APP_REMOVE,
            AuditAction.DENYLIST_ADD, AuditAction.DENYLIST_REMOVE,
            AuditAction.CONNECTION_RENAME, AuditAction.SANDBOX_DELETE, AuditAction.SANDBOX_LIMIT,
            AuditAction.REVOKE, AuditAction.DISCONNECT_ALL,
            AuditAction.ACCESS_PAUSE, AuditAction.ACCESS_RESUME, AuditAction.AGENT_PAUSE, AuditAction.AGENT_RESUME,
            AuditAction.REMOTE_PAUSE, AuditAction.REMOTE_PAUSE_AGENT, AuditAction.REMOTE_REVOKE, AuditAction.REMOTE_DISCONNECT_ALL, AuditAction.SIGNIN_ENDED,
        ),
    ),
    COMMAND(setOf(AuditAction.CMD, AuditAction.SMS_SEND, AuditAction.RUNTIME_EXEC)),
    ;

    companion object {
        fun find(action: String): SyncShare {
            val known = AuditAction.find(action) ?: return ACTION_AND_TIME
            return entries.firstOrNull { known in it.actions } ?: ACTION_AND_TIME
        }
    }
}
