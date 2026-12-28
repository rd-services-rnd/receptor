package receptor.core.auth

import receptor.core.audit.AuditAction
import receptor.core.remote.ConnectionRef

internal class GrantEndings(
    private val store: OAuthStore,
    private val signIns: PendingSignIns,
    private val signInLock: Any,
    private val log: (AuditAction, String, String) -> Unit,
) {
    fun signOut(ref: String): String? = synchronized(signInLock) {
        val current = store.connections().singleOrNull { it.path == SignInPath.ReceptorAddress && it.hostedRef() == ref } ?: return null
        signIns.listAll().forEach {
            val decision = it.findDecision()
            if (decision?.replacement?.grant == current.grant) decision.replacement = null
        }
        store.deleteCodesAndTokens(current.id)
        log(AuditAction.SIGNIN_ENDED, current.name, "ok")
        current.id
    }

    fun applyToCurrentConnection(ref: String, apply: (String) -> Boolean): Boolean = synchronized(signInLock) {
        val current = store.connections().singleOrNull { it.hostedRef() == ref } ?: return false
        apply(current.id)
    }

    private val ended = mutableSetOf<ConnectionRef>()

    fun acknowledgeAndListEnded(sent: Set<ConnectionRef>): Set<ConnectionRef> = synchronized(signInLock) {
        ended.removeAll(sent)
        ended.toSet()
    }

    fun recordEnded(connection: Connection?) {
        if (connection?.path == SignInPath.ReceptorAddress) ended.add(ConnectionRef.parse(connection.hostedRef()))
    }

    fun revoke(connectionId: String) = synchronized(signInLock) {
        val connection = store.connection(connectionId)
        store.deleteConnection(connectionId)
        recordEnded(connection)
    }
}
