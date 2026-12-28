package receptor.core.wire

import receptor.core.sandbox.SandboxSlot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PeerTest {
    private val uid = 10_215

    @Test fun theFrontShellSignedWithReceptorsKeyIsTheFront() {
        assertEquals(Peer(PeerApp.Front, uid), Peer.find(uid, listOf("app.receptor.runtime"), hasReceptorCertificate = true))
    }

    @Test fun eachSandboxSignedWithReceptorsKeyIsThatSandbox() {
        SandboxSlot.entries.forEach { slot ->
            assertEquals(Peer(PeerApp.Sandbox(slot), uid), Peer.find(uid, listOf(slot.packageName), hasReceptorCertificate = true))
        }
    }

    @Test fun aKnownPackageWithoutReceptorsCertificateIsNotTrusted() {
        assertNull(Peer.find(uid, listOf("app.receptor.runtime"), hasReceptorCertificate = false))
        assertNull(Peer.find(uid, listOf(SandboxSlot.OFFLINE1.packageName), hasReceptorCertificate = false))
    }

    @Test fun anUnknownPackageIsNotTrustedEvenWithReceptorsCertificate() {
        assertNull(Peer.find(uid, listOf("app.receptor.broker"), hasReceptorCertificate = true))
        assertNull(Peer.find(uid, listOf("com.example.app"), hasReceptorCertificate = true))
        assertNull(Peer.find(uid, listOf("app.receptor.sandbox.online5"), hasReceptorCertificate = true))
    }

    @Test fun aUidWithNoPackageIsNotTrusted() {
        assertNull(Peer.find(uid, emptyList(), hasReceptorCertificate = true))
    }

    @Test fun aSharedUidIsNotTrustedEvenWhenEveryPackageIsReceptors() {
        assertNull(Peer.find(uid, listOf("app.receptor.runtime", SandboxSlot.ONLINE1.packageName), hasReceptorCertificate = true))
        assertNull(Peer.find(uid, listOf("app.receptor.runtime", "app.receptor.runtime"), hasReceptorCertificate = true))
    }

    @Test fun aRemovedPackageIsASandboxOnlyWhenItIsASlotWithAUid() {
        assertEquals(Peer(PeerApp.Sandbox(SandboxSlot.ONLINE3), uid), Peer.findSandbox(SandboxSlot.ONLINE3.packageName, uid))
        assertNull(Peer.findSandbox("app.receptor.runtime", uid))
        assertNull(Peer.findSandbox("com.example.app", uid))
        assertNull(Peer.findSandbox(null, uid))
        assertNull(Peer.findSandbox(SandboxSlot.ONLINE3.packageName, -1))
    }

    @Test fun receptorsOwnPackagesAreTheBrokerTheFrontShellAndEverySandbox() {
        assertEquals(setOf("app.receptor.broker", "app.receptor.runtime") + SandboxSlot.packageNames, Wire.RECEPTOR_PACKAGES)
    }

    @Test fun aUidHasReceptorsCertificateOnlyWhenItHoldsEveryOneOfReceptorsDigests() {
        val first = byteArrayOf(1)
        val second = byteArrayOf(2)
        assertTrue(Peer.hasReceptorCertificate(listOf(first, second)) { true })
        assertFalse(Peer.hasReceptorCertificate(listOf(first, second)) { it.contentEquals(first) })
        assertFalse(Peer.hasReceptorCertificate(emptyList()) { true })
    }
}
