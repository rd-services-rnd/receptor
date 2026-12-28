package app.receptor.androidkit

import receptor.core.sandbox.SandboxSlot
import receptor.core.wire.Peer
import receptor.core.wire.PeerApp
import receptor.core.wire.Wire
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ReceptorPeerLookupTest {
    @Test fun returnsTheMatchingPeerWhenSignerAndPackageMatchAndCachesOwnSigners() {
        val certBytes = "receptor-signer".toByteArray()
        val expectedDigest = ReceptorPeerLookup.sha256(certBytes)
        var signerLoads = 0
        val lookup = ReceptorPeerLookup(
            loadOwnSigners = {
                signerLoads++
                listOf(certBytes)
            },
            findPackagesForUid = { uid ->
                when (uid) {
                    10042 -> listOf(Wire.FRONT_SHELL_PACKAGE)
                    10043 -> listOf(SandboxSlot.OFFLINE1.packageName)
                    else -> emptyList()
                }
            },
            hasSigningCertificate = { _, digest -> digest.contentEquals(expectedDigest) },
        )

        assertEquals(Peer(PeerApp.Front, 10042), lookup.find(10042))
        assertEquals(Peer(PeerApp.Sandbox(SandboxSlot.OFFLINE1), 10043), lookup.find(10043))
        assertEquals(1, signerLoads)
    }

    @Test fun returnsNullWhenTheCallerDoesNotHaveTheReceptorCertificate() {
        val lookup = ReceptorPeerLookup(
            loadOwnSigners = { listOf("receptor-signer".toByteArray()) },
            findPackagesForUid = { listOf(Wire.FRONT_SHELL_PACKAGE) },
            hasSigningCertificate = { _, _ -> false },
        )

        assertNull(lookup.find(10042))
    }

    @Test fun returnsNullWhenOwnSignersAreMissingOrUidHasNoPackages() {
        val noSigners = ReceptorPeerLookup(
            loadOwnSigners = { emptyList() },
            findPackagesForUid = { listOf(Wire.FRONT_SHELL_PACKAGE) },
            hasSigningCertificate = { _, _ -> true },
        )
        val noPackages = ReceptorPeerLookup(
            loadOwnSigners = { listOf("receptor-signer".toByteArray()) },
            findPackagesForUid = { emptyList() },
            hasSigningCertificate = { _, _ -> true },
        )

        assertNull(noSigners.find(10042))
        assertNull(noPackages.find(10042))
    }
}
