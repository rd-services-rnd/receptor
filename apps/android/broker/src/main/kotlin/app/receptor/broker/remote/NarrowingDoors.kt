package app.receptor.broker.remote

import receptor.core.audit.AuditAction
import receptor.core.remote.ConnectionRef

interface NarrowingDoors {
    fun pause(action: AuditAction)

    fun pauseAgent(ref: ConnectionRef, action: AuditAction)

    fun signOut(ref: ConnectionRef)

    fun revoke(ref: ConnectionRef, action: AuditAction)

    fun disconnectAll(action: AuditAction)
}
