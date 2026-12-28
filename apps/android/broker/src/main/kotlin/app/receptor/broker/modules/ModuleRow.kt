package app.receptor.broker.modules

import receptor.core.modules.ModuleInterface
import receptor.core.modules.ModuleStatus

internal data class ModuleRow(
    val primary: InstalledModule,
    val members: List<InstalledModule>,
) {
    val packageName: String get() = primary.candidate.packageName
    val label: String get() = primary.candidate.pkg.label
    val slots: List<InstalledModule> get() = members.drop(1)
    val isOn: Boolean get() = primary.isApproved && primary.status == ModuleStatus.On
}

internal fun findModuleSection(modules: List<InstalledModule>): List<ModuleRow>? {
    if (modules.isEmpty()) return null
    val candidates = modules.map { it.candidate }
    val byPackage = modules.associateBy { it.candidate.packageName }
    val folded = mutableSetOf<String>()
    val groups = mutableMapOf<String, List<InstalledModule>>()
    for (module in modules) {
        val parsed = module.candidate.parsed ?: continue
        if (ModuleInterface.Standard.CODE.version !in parsed.interfaces || parsed.slot != null) continue
        val approval = ModuleApproval.find(module.candidate.packageName, candidates) ?: continue
        if (approval.primary.packageName != module.candidate.packageName) continue
        groups[module.candidate.packageName] = approval.members.mapNotNull { byPackage[it.packageName] }
        approval.slots.forEach { folded += it.packageName }
    }
    return modules.mapNotNull { module ->
        val packageName = module.candidate.packageName
        if (packageName in folded) null else ModuleRow(module, groups[packageName] ?: listOf(module))
    }
}
