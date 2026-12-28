package app.receptor.broker.sandbox

import app.receptor.broker.agents.AgentWrite
import receptor.core.sandbox.SandboxSlot

class SandboxLeaving(private val assignments: SandboxAssignments, private val showAppInfo: (connectionId: String, SandboxSlot) -> Unit) {
    fun leave(connectionId: String, keepsFiles: Boolean, write: AgentWrite): Boolean {
        if (!assignments.keepThen(connectionId, write.saveIfUnchanged)) return false
        write.onSaved()
        if (!keepsFiles) deleteKept(connectionId)
        return true
    }

    fun remove(connectionId: String, disconnect: () -> Boolean): Boolean {
        val own = assignments.findOwn(connectionId)
        if (!disconnect()) return false
        own?.let { openForRemoval(connectionId, it.slot) }
        return true
    }

    fun deleteKept(connectionId: String) {
        assignments.findKeptSlot(connectionId)?.let { showAppInfo(connectionId, it) }
    }

    private fun openForRemoval(connectionId: String, slot: SandboxSlot) {
        assignments.holdForUninstall(slot)
        showAppInfo(connectionId, slot)
    }
}
