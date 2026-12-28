package app.receptor.broker.modules

import receptor.core.modules.DeclarationResult
import receptor.core.modules.ModuleDeclaration
import receptor.core.modules.ModuleInterface

internal data class ModuleCandidate(
    val pkg: DiscoveredPackage,
    val declaration: DeclarationResult,
    val signersInAndroid: Set<String>,
    val services: Map<ModuleInterface, DiscoveredService> = emptyMap(),
) {
    val packageName: String get() = pkg.packageName
    val parsed: ModuleDeclaration? get() = (declaration as? DeclarationResult.Valid)?.declaration
    val hasVerifiedSigners: Boolean get() = pkg.signerDigests.isNotEmpty() && signersInAndroid.containsAll(pkg.signerDigests)
}
