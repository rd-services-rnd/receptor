package receptor.core.sandbox

import receptor.core.policy.CodeAccess
import receptor.core.wire.Peer
import receptor.core.wire.PeerApp

data class SandboxAssignment(val slot: SandboxSlot, val uid: Int, val id: String) {
    val peer: Peer get() = Peer(PeerApp.Sandbox(slot), uid)

    companion object {
        fun fits(slot: SandboxSlot, code: CodeAccess): Boolean = code.runsCode && slot.hasInternet == (code == CodeAccess.ONLINE)
    }
}
