package app.receptor.androidkit

import android.content.Context
import android.content.pm.PackageManager
import receptor.core.wire.Peer
import java.security.MessageDigest

class ReceptorPeerLookup internal constructor(
    private val loadOwnSigners: () -> List<ByteArray>,
    private val findPackagesForUid: (Int) -> List<String>,
    private val hasSigningCertificate: (Int, ByteArray) -> Boolean,
) {
    constructor(context: Context) : this(
        loadOwnSigners = {
            val signing = context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.GET_SIGNING_CERTIFICATES,
            ).signingInfo
            signing?.apkContentsSigners.orEmpty().map { it.toByteArray() }
        },
        findPackagesForUid = { uid ->
            context.packageManager.getPackagesForUid(uid)?.toList().orEmpty()
        },
        hasSigningCertificate = { uid, digest ->
            context.packageManager.hasSigningCertificate(uid, digest, PackageManager.CERT_INPUT_SHA256)
        },
    )

    private val ownCertificateDigests: List<ByteArray> by lazy {
        loadOwnSigners().map { sha256(it) }
    }

    fun find(uid: Int): Peer? {
        val packages = findPackagesForUid(uid)
        val hasReceptorCertificate = Peer.hasReceptorCertificate(ownCertificateDigests) { digest ->
            hasSigningCertificate(uid, digest)
        }
        return Peer.find(uid, packages, hasReceptorCertificate)
    }

    internal companion object {
        const val DIGEST = "SHA-256"

        fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance(DIGEST).digest(bytes)
    }
}
