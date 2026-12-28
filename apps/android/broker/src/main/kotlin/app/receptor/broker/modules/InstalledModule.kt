package app.receptor.broker.modules

import receptor.core.modules.DeclaredGrant
import receptor.core.modules.DeclaredSwitch
import receptor.core.modules.ModuleInterface
import receptor.core.modules.ModuleAbility
import receptor.core.modules.ModuleStatus

internal data class InstalledModule(
    val candidate: ModuleCandidate,
    val status: ModuleStatus,
    val isApproved: Boolean,
    val serving: Set<ModuleInterface>,
    val approvedSignerDigests: Set<String> = emptySet(),
    val approvedTiers: Map<ModuleInterface, ModuleAbility.Tier> = emptyMap(),
    val effectiveInterfaces: Set<ModuleInterface> = emptySet(),
    val wasJustTurnedOff: Boolean = false,
) {
    fun findApprovedGrant(id: String): DeclaredGrant? {
        if (!isApproved || status != ModuleStatus.On) return null
        return candidate.parsed?.settings?.grants?.singleOrNull { it.label.id == id && it.label.target in serving }
    }

    fun listApprovedSwitches(): List<DeclaredSwitch> {
        if (!isApproved || status != ModuleStatus.On) return emptyList()
        return candidate.parsed?.settings?.switches.orEmpty().filter { it.label.target in serving }
    }
}
