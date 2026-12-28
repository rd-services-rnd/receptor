package app.receptor.broker.modules

import receptor.core.modules.CertificateDigest
import receptor.core.modules.ModuleAbility
import receptor.core.modules.ModuleInterface

internal data class ModuleEndpoint(
    val standard: ModuleInterface.Standard,
    val service: DiscoveredService,
    val pkg: DiscoveredPackage,
    val pinnedDigests: Set<String>,
    val approvedTier: ModuleAbility.Tier,
) {
    fun isCurrent(packages: ModulePackages): Boolean {
        val current = packages.findPackage(pkg.packageName) ?: return false
        if (current != pkg) return false
        return CertificateDigest.matchesPinnedSigners(pinnedDigests, current.signerDigests) {
            packages.hasSigningCertificate(pkg.packageName, it) == true
        } && packages.listModuleServices()?.contains(service) == true
    }
}
