package receptor.core.modules

import receptor.core.sandbox.SandboxSlot

data class ApprovedAbility(
    val id: String,
    val target: ModuleInterface,
    val tier: ModuleAbility.Tier,
)

data class ApprovedModule(
    val packageName: String,
    val installedAtMs: Long,
    val moduleId: String,
    val slot: SandboxSlot?,
    val signerDigests: Set<String>,
    val declarationHash: String,
    val interfaces: Set<ModuleInterface>,
    val abilities: Map<String, ApprovedAbility>,
    val state: State,
    val access: ModuleAndroidAccess = ModuleAndroidAccess.NONE,
    val requires: Set<ModuleInterface> = emptySet(),
) {
    enum class State(val key: String) {
        ENABLED("enabled"),
        DISABLED("disabled"),
        BLOCKED("blocked"),
        ;

        companion object {
            fun find(key: String): State? = entries.firstOrNull { it.key == key }
        }
    }

    val isEnabled: Boolean get() = state == State.ENABLED

    fun withState(next: State): ApprovedModule = copy(state = next)

    companion object {
        fun approve(
            packageName: String,
            installedAtMs: Long,
            signerDigests: Set<String>,
            declaration: ModuleDeclaration,
            access: ModuleAndroidAccess = ModuleAndroidAccess.NONE,
        ): ApprovedModule {
            require(ModulePackageName.isValid(packageName)) { "Invalid package name" }
            require(installedAtMs > 0) { "Invalid package installation time" }
            require(signerDigests.isNotEmpty() && signerDigests.all(CertificateDigest::isValidHex)) {
                "signerDigests must be non-empty valid SHA-256 hex strings"
            }
            return ApprovedModule(
                packageName = packageName,
                installedAtMs = installedAtMs,
                moduleId = declaration.id,
                slot = declaration.slot,
                signerDigests = signerDigests.toSet(),
                declarationHash = declaration.approvalHash,
                interfaces = declaration.interfaces,
                abilities = declaration.abilities.mapValues { (_, ability) ->
                    ApprovedAbility(ability.id, ability.target, ability.tier)
                },
                state = State.ENABLED,
                access = access,
                requires = declaration.requires,
            )
        }
    }
}
