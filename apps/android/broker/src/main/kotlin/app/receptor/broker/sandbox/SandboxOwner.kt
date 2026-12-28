package app.receptor.broker.sandbox

import app.receptor.broker.BrokerApp
import receptor.core.auth.Connection
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxSlot
import receptor.core.wire.PeerInstance
import receptor.core.wire.SandboxAccess

internal data class SandboxOwner(val connectionId: String, val assignment: SandboxAssignment, val connection: Connection?)

internal fun BrokerApp.findSandboxOwner(front: PeerInstance, slot: SandboxSlot, access: SandboxAccess): SandboxOwner? {
    if (this.access.isPaused()) return null
    return sandboxes.listCurrent(slot).entries.firstNotNullOfOrNull { (connectionId, assignment) ->
        if (peers.find(assignment.uid) != assignment.peer) return@firstNotNullOfOrNull null
        when (access) {
            is SandboxAccess.Assignment -> SandboxOwner(connectionId, assignment, null).takeIf { assignment.id == access.token }
            is SandboxAccess.Grant -> {
                if (agentPauses.isPaused(connectionId)) return@firstNotNullOfOrNull null
                val grant = callGrants.findSandboxGrant(access.token, front, assignment)
                    ?: return@firstNotNullOfOrNull null
                val connection = auth.connectionForGrant(grant) ?: return@firstNotNullOfOrNull null
                SandboxOwner(connectionId, assignment, connection).takeIf { connection.id == connectionId }
            }
        }
    }
}
