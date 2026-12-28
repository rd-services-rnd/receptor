package receptor.core.modules

import receptor.core.sandbox.SandboxSlot

data class ModuleChange(
    val hasChangedId: Boolean,
    val hasChangedSlot: Boolean,
    val newInterfaces: Set<ModuleInterface>,
    val abilitiesNeedingApproval: Set<String>,
    val newPermissions: Set<String> = emptySet(),
    val needsSettingsReview: Boolean = false,
    val addsInternet: Boolean = false,
    val newRequirements: Set<ModuleInterface> = emptySet(),
) {
    val hasMoreAndroidAccess: Boolean get() = newPermissions.isNotEmpty() || addsInternet

    private val hasChangedScope: Boolean
        get() = hasChangedId || hasChangedSlot || newInterfaces.isNotEmpty() || newRequirements.isNotEmpty() ||
            abilitiesNeedingApproval.isNotEmpty() || hasMoreAndroidAccess

    val needsApproval: Boolean get() = needsSettingsReview || hasChangedScope

    val hasOnlyChangedText: Boolean get() = needsSettingsReview && !hasChangedScope

    fun listNewAbilities(proposed: ModuleDeclaration): List<ModuleAbility> =
        proposed.abilities.values.filter { it.id in abilitiesNeedingApproval }.sortedBy(ModuleAbility::id)

    companion object {
        fun compare(approved: ModuleDeclaration, proposed: ModuleDeclaration): ModuleChange = compareScope(
            approvedHash = approved.approvalHash,
            approvedId = approved.id,
            approvedSlot = approved.slot,
            approvedInterfaces = approved.interfaces,
            approvedAbilities = approved.abilities.mapValues { (_, ability) -> ApprovedAbility(ability.id, ability.target, ability.tier) },
            approvedRequires = approved.requires,
            proposed = proposed,
        )

        fun compare(
            approved: ApprovedModule,
            proposed: ModuleDeclaration,
            proposedAccess: ModuleAndroidAccess = ModuleAndroidAccess.NONE,
        ): ModuleChange = compareScope(
            approvedHash = approved.declarationHash,
            approvedId = approved.moduleId,
            approvedSlot = approved.slot,
            approvedInterfaces = approved.interfaces,
            approvedAbilities = approved.abilities,
            approvedRequires = approved.requires,
            proposed = proposed,
        ).copy(
            newPermissions = proposedAccess.permissions.toSet() - approved.access.permissions.toSet(),
            addsInternet = proposedAccess.hasInternet && !approved.access.hasInternet,
        )

        private fun compareScope(
            approvedHash: String,
            approvedId: String,
            approvedSlot: SandboxSlot?,
            approvedInterfaces: Set<ModuleInterface>,
            approvedAbilities: Map<String, ApprovedAbility>,
            approvedRequires: Set<ModuleInterface>,
            proposed: ModuleDeclaration,
        ): ModuleChange = ModuleChange(
            needsSettingsReview = (!proposed.settings.isEmpty || proposed.guides.isNotEmpty()) && !proposed.matchesApproval(approvedHash),
            hasChangedId = approvedId != proposed.id,
            hasChangedSlot = approvedSlot != proposed.slot,
            newInterfaces = proposed.interfaces - approvedInterfaces,
            newRequirements = proposed.requires - approvedRequires,
            abilitiesNeedingApproval = proposed.abilities.values.filter { ability ->
                val previous = approvedAbilities[ability.id]
                previous == null || previous.target != ability.target || previous.tier < ability.tier
            }.mapTo(linkedSetOf(), ModuleAbility::id),
        )
    }
}
