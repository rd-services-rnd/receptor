package receptor.core.audit

enum class ShownSystemAction(private val action: AuditAction, private val isShownOutcome: (String) -> Boolean = { true }) {
    UPDATE_DONE(AuditAction.UPDATE_DONE),
    TRIGGER_FIRE(AuditAction.TRIGGER_FIRE),
    FILES_ENDED(AuditAction.FILES_ENDED),
    FILES_DOWNLOAD_HELD(AuditAction.FILES_DOWNLOAD_HELD),
    HOSTED_GIVE_UP(AuditAction.HOSTED_GIVE_UP),
    SHELL_LATE_HEARTBEAT(AuditAction.SHELL_LATE_HEARTBEAT),
    SIGNIN_ENDED(AuditAction.SIGNIN_ENDED),
    SIGNIN_REFUSED(AuditAction.SIGNIN_REFUSED),
    SIGNIN_TOKEN(AuditAction.SIGNIN_TOKEN, { it == SignInRefusal.OUTCOME }),
    TOKEN_REFUSED(AuditAction.TOKEN_REFUSED),
    GATEWAY_USAGE_LIMIT(AuditAction.GATEWAY_USAGE_LIMIT),
    MODULE_OFF(AuditAction.MODULE_OFF),
    MODULE_BLOCKED(AuditAction.MODULE_BLOCKED),
    RISK_OFF(AuditAction.RISK_OFF),
    ;

    companion object {
        fun find(entry: AuditEntry): ShownSystemAction? =
            entries.firstOrNull { it.action.key == entry.action && it.isShownOutcome(entry.outcome) }

        fun isHiddenFromOwner(entry: AuditEntry): Boolean = entry.actor == AuditActor.SYSTEM && find(entry) == null
    }
}
