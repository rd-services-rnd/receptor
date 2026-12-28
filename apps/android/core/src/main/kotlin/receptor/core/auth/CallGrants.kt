package receptor.core.auth

import receptor.core.Clock
import receptor.core.Ids
import receptor.core.mcp.ExecInput
import receptor.core.wire.GrantPresenter
import receptor.core.wire.Peer
import receptor.core.wire.PeerInstance

class CallGrants(private val clock: Clock, private val ids: Ids) {
    private class Entry(val connectionGrant: String, val requester: PeerInstance, val presenter: GrantPresenter, var expiresAtMs: Long)

    sealed interface Resolution {
        data object Ended : Resolution
        data class Active(val connectionGrant: String, val assignmentId: String? = null) : Resolution
    }

    private val entries = HashMap<String, Entry>()

    @Synchronized
    fun create(connectionGrant: String, requester: PeerInstance, presenter: GrantPresenter, lifetimeMs: Long): String {
        val now = clock.now()
        entries.values.removeAll { it.expiresAtMs <= now }
        val grant = PREFIX + ids.token(24)
        entries[grant] = Entry(connectionGrant, requester, presenter, now + lifetimeMs)
        return grant
    }

    fun createForLiveConnection(
        connectionGrant: String,
        requester: PeerInstance,
        presenter: GrantPresenter,
        lifetimeMs: Long,
        isLiveConnectionGrant: (String) -> Boolean,
    ): String {
        require(findConnectionGrant(connectionGrant) == null && isLiveConnectionGrant(connectionGrant)) { "unknown or closed connection" }
        return create(connectionGrant, requester, presenter, lifetimeMs)
    }

    @Synchronized
    fun findConnectionGrant(callGrant: String): String? = findLiveEntry(callGrant)?.connectionGrant

    @Synchronized
    fun resolve(presented: String, presenter: PeerInstance): Resolution {
        val entry = findLiveEntry(presented)?.takeIf { it.presenter.admits(presenter) } ?: return Resolution.Ended
        return Resolution.Active(entry.connectionGrant, (entry.presenter as? GrantPresenter.AnyInstanceOf)?.assignmentId)
    }

    @Synchronized
    fun extend(callGrant: String, requester: PeerInstance, lifetimeMs: Long): Boolean {
        val entry = findLiveEntry(callGrant)?.takeIf { it.requester == requester } ?: return false
        entry.expiresAtMs = maxOf(entry.expiresAtMs, clock.now() + lifetimeMs)
        return true
    }

    @Synchronized
    fun findSandboxGrant(callGrant: String, requester: PeerInstance, sandbox: receptor.core.sandbox.SandboxAssignment): String? =
        findLiveEntry(callGrant)
            ?.takeIf { it.requester == requester && it.presenter == GrantPresenter.AnyInstanceOf(sandbox.peer, sandbox.id) }
            ?.connectionGrant

    @Synchronized
    fun delete(callGrant: String) {
        entries.remove(callGrant)
    }

    @Synchronized
    fun deleteForConnection(connectionGrant: String) {
        entries.values.removeAll { it.connectionGrant == connectionGrant }
    }

    @Synchronized
    fun deleteAll() = entries.clear()

    @Synchronized
    fun deleteBoundTo(peer: Peer) {
        entries.values.removeAll { it.presenter.peer == peer }
    }

    private fun findLiveEntry(callGrant: String): Entry? = entries[callGrant]?.takeIf { it.expiresAtMs > clock.now() }

    companion object {
        private const val PREFIX = "rc_"
        private const val END_SLACK_MS = 60_000L

        const val MIN_LIFETIME_MS = 1_000L
        val MAX_LIFETIME_MS = lifetimeMs(ExecInput.MAX_TIMEOUT_SECONDS)

        fun lifetimeMs(timeoutS: Int): Long = timeoutS * 1000L + END_SLACK_MS
    }
}
