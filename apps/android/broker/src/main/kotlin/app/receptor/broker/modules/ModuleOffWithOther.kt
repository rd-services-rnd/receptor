package app.receptor.broker.modules

import app.receptor.broker.BrokerApp
import receptor.core.modules.ModuleStatus

internal data class ModuleOffWithOther(val module: InstalledModule, val other: InstalledModule)

internal fun toModulesOffWithOther(installed: List<InstalledModule>, known: Map<String, String>): Map<String, String> = buildMap {
    for (module in installed) {
        if (module.isApproved || module.status != ModuleStatus.Off) continue
        val packageName = module.candidate.packageName
        val other = if (module.wasJustTurnedOff) findModuleItLost(module, installed) else known[packageName]
        if (other != null && installed.any { it.candidate.packageName == other }) put(packageName, other)
    }
}

private fun findModuleItLost(module: InstalledModule, installed: List<InstalledModule>): String? {
    val required = module.candidate.parsed?.requires.orEmpty()
    return installed.firstOrNull { other ->
        (other.status is ModuleStatus.NeedsReapproval || other.status == ModuleStatus.Blocked) &&
            other.candidate.parsed?.interfaces.orEmpty().any { it in required }
    }?.candidate?.packageName
}

internal fun listModulesReadyToReturn(installed: List<InstalledModule>, offWithOther: Map<String, String>): List<ModuleOffWithOther> {
    val byPackage = installed.associateBy { it.candidate.packageName }
    return offWithOther.mapNotNull { (packageName, otherPackage) ->
        val module = byPackage[packageName] ?: return@mapNotNull null
        val other = byPackage[otherPackage]?.takeIf { it.isApproved } ?: return@mapNotNull null
        ModuleOffWithOther(module, other)
    }
}

internal fun BrokerApp.refreshModulesOffWithOther() {
    val installed = modules.listInstalled()
    if (installed.isEmpty()) return
    val known = notices.listModulesOffWithOther()
    val current = toModulesOffWithOther(installed, known)
    if (current != known) notices.replaceModulesOffWithOther(current)
}
