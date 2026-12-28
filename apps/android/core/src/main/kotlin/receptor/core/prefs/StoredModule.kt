package receptor.core.prefs

import kotlinx.serialization.Serializable
import receptor.core.ReceptorJson
import receptor.core.modules.ApprovedAbility
import receptor.core.modules.AndroidPermissionName
import receptor.core.modules.ApprovedModule
import receptor.core.modules.CertificateDigest
import receptor.core.modules.ModuleAbility
import receptor.core.modules.ModuleAndroidAccess
import receptor.core.modules.ModuleDeclarationLimits
import receptor.core.modules.ModuleInterface
import receptor.core.modules.ModulePackageName
import receptor.core.sandbox.SandboxSlot

@Serializable
data class StoredModuleAbility(
    val id: String,
    val target: String,
    val tier: String,
)

@Serializable
data class StoredModule(
    val packageName: String,
    val installedAtMs: Long,
    val moduleId: String,
    val signerDigests: List<String>,
    val declarationHash: String,
    val interfaces: List<String>,
    val abilities: List<StoredModuleAbility>,
    val state: String,
    val slot: String? = null,
    val permissions: List<String> = emptyList(),
    val hasInternet: Boolean = false,
    val requires: List<String> = emptyList(),
) {
    companion object {
        fun toStored(record: ApprovedModule): String = ReceptorJson.encodeToString(
            serializer(),
            StoredModule(
                packageName = record.packageName,
                installedAtMs = record.installedAtMs,
                moduleId = record.moduleId,
                signerDigests = record.signerDigests.sorted(),
                declarationHash = record.declarationHash,
                interfaces = record.interfaces.map { it.key }.sorted(),
                abilities = record.abilities.values.sortedBy { it.id }.map {
                    StoredModuleAbility(it.id, it.target.key, it.tier.key)
                },
                state = record.state.key,
                slot = record.slot?.key,
                permissions = record.access.permissions,
                hasInternet = record.access.hasInternet,
                requires = record.requires.map { it.key }.sorted(),
            ),
        )

        fun parse(stored: String?, recordInputFailure: (String) -> Unit): ApprovedModule? {
            if (stored == null) return null
            val parsed = runCatching { ReceptorJson.decodeFromString(serializer(), stored) }.getOrNull()
            val record = parsed?.toRecord()
            if (record == null) recordInputFailure("Invalid stored module")
            return record
        }

        private fun StoredModule.toRecord(): ApprovedModule? {
            if (!ModulePackageName.isValid(packageName) || installedAtMs <= 0) return null
            if (moduleId.length > ModuleDeclarationLimits.MAX_ID_CHARS || !ModuleDeclarationLimits.moduleIdPattern.matches(moduleId)) return null
            if (signerDigests.isEmpty() || signerDigests.toSet().size != signerDigests.size ||
                signerDigests.any { !CertificateDigest.isValidHex(it) }
            ) return null
            if (!CertificateDigest.isValidHex(declarationHash)) return null
            if (interfaces.isEmpty()) return null
            val parsedInterfaces = interfaces.map { ModuleInterface.find(it) ?: return null }.toSet()
            if (parsedInterfaces.size != interfaces.size) return null
            val parsedRequires = requires.map { ModuleInterface.find(it) ?: return null }.toSet()
            if (parsedRequires.size != requires.size || parsedRequires.any { it in parsedInterfaces }) return null
            val parsedAbilities = linkedMapOf<String, ApprovedAbility>()
            for (ability in abilities) {
                if (ability.id.length > ModuleDeclarationLimits.MAX_ABILITY_ID_CHARS || !ModuleDeclarationLimits.abilityIdPattern.matches(ability.id)) return null
                val target = ModuleInterface.find(ability.target) ?: return null
                if (target !in parsedInterfaces) return null
                val tier = ModuleAbility.Tier.entries.firstOrNull { it.key == ability.tier } ?: return null
                if (parsedAbilities.put(ability.id, ApprovedAbility(ability.id, target, tier)) != null) return null
            }
            if (permissions.size > AndroidPermissionName.MAX_COUNT || !permissions.all(AndroidPermissionName::isValid)) return null
            val parsedState = ApprovedModule.State.find(state) ?: return null
            val parsedSlot = slot?.let { key ->
                if (ModuleInterface.Standard.CODE.version !in parsedInterfaces) return null
                SandboxSlot.findByKey(key) ?: return null
            }
            return ApprovedModule(
                packageName = packageName,
                installedAtMs = installedAtMs,
                moduleId = moduleId,
                slot = parsedSlot,
                signerDigests = signerDigests.toSet(),
                declarationHash = declarationHash,
                interfaces = parsedInterfaces,
                abilities = parsedAbilities,
                state = parsedState,
                access = ModuleAndroidAccess(permissions, hasInternet),
                requires = parsedRequires,
            )
        }
    }
}
