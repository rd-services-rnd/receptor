package app.receptor.module

import android.content.Context
import android.content.pm.PackageManager
import receptor.core.catchAndRecordFailure
import receptor.core.sha256
import receptor.core.toHex
import receptor.core.wire.Wire

internal class BrokerCaller(context: Context, private val recordFailure: (String) -> Unit) {
    private val packages = context.packageManager
    private val ownPackage = context.packageName

    fun isAllowed(uid: Int): Boolean = isSignedCaller(uid, Wire.BROKER_PACKAGE)

    fun isPinUnlock(uid: Int): Boolean = isSignedCaller(uid, "app.receptor.module.pin")

    private fun isSignedCaller(uid: Int, pkg: String): Boolean = recordFailure.catchAndRecordFailure("Module caller lookup failed") {
        if (packages.getPackagesForUid(uid)?.singleOrNull() != pkg) return@catchAndRecordFailure false
        val trusted = readSigners(ownPackage)
        val current = readSigners(pkg)
        trusted.isNotEmpty() && trusted.map { it.toHex() }.toSet() == current.map { it.toHex() }.toSet() &&
            trusted.all { packages.hasSigningCertificate(pkg, it, PackageManager.CERT_INPUT_SHA256) }
    }.getOrNull() == true

    private fun readSigners(pkg: String): List<ByteArray> =
        packages.getPackageInfo(pkg, SIGNING_FLAGS).signingInfo?.apkContentsSigners.orEmpty().map { sha256(it.toByteArray()) }

    companion object {
        private val SIGNING_FLAGS = PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
    }
}
