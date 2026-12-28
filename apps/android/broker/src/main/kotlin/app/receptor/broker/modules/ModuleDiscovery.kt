package app.receptor.broker.modules

import receptor.core.modules.ApprovedModule
import receptor.core.modules.CertificateDigest
import receptor.core.modules.DeclarationResult
import receptor.core.modules.ModuleDeclaration
import receptor.core.modules.ModuleDeclarationFailure
import receptor.core.modules.ModuleDeclarationFailure.Field
import receptor.core.modules.ModuleDeclarationFailure.Reason
import receptor.core.modules.ModuleInterface
import receptor.core.modules.ModulePackageName
import receptor.core.modules.ModuleProtocol

internal class ModuleDiscovery(
    private val packages: ModulePackages,
    private val recordFailure: (String) -> Unit,
) {
    data class Scan(val packagesWithServices: Set<String>, val candidates: List<ModuleCandidate>)

    fun findScan(records: List<ApprovedModule>): Scan? {
        val pins = records.associate { it.packageName to it.signerDigests }
        val services = packages.listModuleServices() ?: return null
        val byPackage = services.filter {
            it.isExported && it.requiredPermission == ModuleProtocol.BIND_PERMISSION &&
                ModulePackageName.isValid(it.packageName)
        }.groupBy { it.packageName }
        val candidates = byPackage.mapNotNull { (packageName, group) ->
            val pkg = packages.findPackage(packageName)?.takeIf { it.packageName == packageName } ?: return@mapNotNull null
            val verified = findVerifiedSigners(pkg, pins[packageName].orEmpty()) ?: return@mapNotNull null
            readCandidate(pkg, group, verified)
        }
        return Scan(byPackage.keys, candidates)
    }

    private fun findVerifiedSigners(pkg: DiscoveredPackage, pinned: Set<String>): Set<String>? {
        val verified = mutableSetOf<String>()
        for (digest in pkg.signerDigests + pinned) {
            if (!CertificateDigest.isValidHex(digest)) {
                recordFailure("Invalid module certificate digest")
                return null
            }
            val isVerified = packages.hasSigningCertificate(pkg.packageName, CertificateDigest.parseHex(digest)) ?: return null
            if (isVerified) verified += digest
        }
        return verified
    }

    private fun readCandidate(pkg: DiscoveredPackage, services: List<DiscoveredService>, verified: Set<String>): ModuleCandidate {
        if (pkg.hasTooManyPermissions) return invalid(pkg, verified, Field.PERMISSIONS, Reason.LIMIT)
        return try {
            val declarations = mutableListOf<ModuleDeclaration>()
            val endpoints = mutableMapOf<ModuleInterface, DiscoveredService>()
            for (service in services) {
                val resourceId = service.declarationResourceId ?: return invalid(pkg, verified, Field.DOCUMENT, Reason.MISSING)
                val bytes = packages.readDeclarationBytes(service, resourceId)
                    ?: return invalid(pkg, verified, Field.DOCUMENT, Reason.INVALID)
                val declaration = ModuleDeclaration.parseUtf8(bytes)
                declarations += declaration
                declaration.interfaces.forEach { endpoints[it] = service }
            }
            ModuleCandidate(pkg, DeclarationResult.Valid(ModuleDeclaration.combine(declarations)), verified, endpoints)
        } catch (failure: ModuleDeclarationFailure) {
            invalid(pkg, verified, failure.field, failure.reason)
        }
    }

    private fun invalid(pkg: DiscoveredPackage, verified: Set<String>, field: Field, reason: Reason): ModuleCandidate {
        recordFailure("Invalid module declaration")
        return ModuleCandidate(pkg, DeclarationResult.Invalid(field, reason), verified)
    }
}
