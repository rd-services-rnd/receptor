package receptor.core.wire

import receptor.core.sandbox.SandboxSlot

const val FRONT_UID = 10_100
const val SANDBOX_UID = 10_200

fun buildFrontInstance(id: String) = PeerInstance(Peer(PeerApp.Front, FRONT_UID), RuntimeInstance.parse(id))

fun buildSandboxInstance(slot: SandboxSlot, id: String, uid: Int = SANDBOX_UID) =
    PeerInstance(Peer(PeerApp.Sandbox(slot), uid), RuntimeInstance.parse(id))
