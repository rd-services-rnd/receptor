package app.receptor.broker.modules

import receptor.core.modules.ApprovedModule
import receptor.core.modules.CodeSlotRules
import receptor.core.modules.ModuleAndroidAccess
import receptor.core.modules.ModuleInterface
import receptor.core.modules.ModuleNode
import receptor.core.modules.ModuleProviders

internal data class ModuleApproval(
    val primary: ModuleCandidate,
    val slots: List<ModuleCandidate>,
) {
    val members: List<ModuleCandidate> get() = listOf(primary) + slots

    val offers: List<ModuleProviders.Offer>
        get() = members.map { member ->
            ModuleProviders.Offer(
                member.packageName,
                requireNotNull(member.parsed).interfaces.filterTo(linkedSetOf()) {
                    ModuleInterface.findStandard(it) != null && (member == primary || it != CODE)
                },
            )
        }

    fun toNodes(): List<ModuleNode> = members.zip(offers) { member, offer ->
        ModuleNode(offer.packageName, offer.interfaces, requireNotNull(member.parsed).requires)
    }

    fun toRecords(): List<ApprovedModule> = members.map {
        ApprovedModule.approve(
            it.packageName, it.pkg.installedAtMs, it.pkg.signerDigests, requireNotNull(it.parsed),
            ModuleAndroidAccess(it.pkg.requestedPermissions, it.pkg.hasInternet),
        )
    }

    companion object {
        private val CODE = ModuleInterface.Standard.CODE.version

        fun find(packageName: String, candidates: List<ModuleCandidate>): ModuleApproval? {
            val selected = candidates.firstOrNull { it.packageName == packageName } ?: return null
            val declaration = selected.parsed ?: return null
            if (!selected.hasVerifiedSigners) return null
            if (CODE !in declaration.interfaces) return ModuleApproval(selected, emptyList())

            val group = candidates.filter { candidate ->
                val parsed = candidate.parsed ?: return@filter false
                candidate.hasVerifiedSigners && parsed.id == declaration.id &&
                    CODE in parsed.interfaces && candidate.pkg.signerDigests == selected.pkg.signerDigests
            }
            val primary = group.singleOrNull { it.parsed?.slot == null }
                ?.takeIf { CodeSlotRules.isValidCandidate(it.packageName, null, it.pkg.hasInternet) }
                ?: return null
            val slots = group.filter { it.parsed?.slot != null }
                .groupBy { it.parsed?.slot }
                .values
                .mapNotNull { claimants ->
                    val only = claimants.singleOrNull() ?: return@mapNotNull null
                    val slot = only.parsed?.slot ?: return@mapNotNull null
                    only.takeIf { CodeSlotRules.isValidGroupMember(primary.packageName, only.packageName, slot, only.pkg.hasInternet) }
                }
                .sortedBy { it.packageName }
            if (selected != primary && selected !in slots) return null
            return ModuleApproval(primary, slots)
        }
    }
}
