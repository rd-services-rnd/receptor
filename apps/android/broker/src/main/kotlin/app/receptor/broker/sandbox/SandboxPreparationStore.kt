package app.receptor.broker.sandbox

import receptor.core.sandbox.SandboxSlot

interface SandboxPreparationStore {
    fun isTrackingPrepared(): Boolean
    fun saveTrackingPrepared()
    fun findPrepared(slot: SandboxSlot): String?
    fun savePrepared(slot: SandboxSlot, assignmentId: String)
    fun deletePrepared(slot: SandboxSlot)
}
