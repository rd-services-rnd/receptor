package receptor.core.wire

import receptor.core.sandbox.SandboxSlot

data class Peer(val app: PeerApp, val uid: Int) {
    companion object {
        fun find(uid: Int, packagesForUid: List<String>, hasReceptorCertificate: Boolean): Peer? {
            if (!hasReceptorCertificate) return null
            val packageName = packagesForUid.singleOrNull() ?: return null
            return PeerApp.find(packageName)?.let { Peer(it, uid) }
        }

        fun hasReceptorCertificate(receptorCertificateDigests: List<ByteArray>, holds: (ByteArray) -> Boolean): Boolean =
            receptorCertificateDigests.isNotEmpty() && receptorCertificateDigests.all(holds)

        fun findSandbox(packageName: String?, uid: Int): Peer? {
            if (packageName == null || uid < 0) return null
            val slot = SandboxSlot.findByPackage(packageName) ?: return null
            return Peer(PeerApp.Sandbox(slot), uid)
        }
    }
}
