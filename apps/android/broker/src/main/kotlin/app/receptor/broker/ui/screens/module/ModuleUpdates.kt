package app.receptor.broker.ui.screens.module

import app.receptor.broker.modules.findModuleSection
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.modules.InstalledModule
import app.receptor.broker.problems.listBlockedModules
import app.receptor.broker.ui.Route
import receptor.core.prefs.NoticeKind
import receptor.core.toAndList

internal data class ModuleUpdate(val packageName: String, val label: String, val isOff: Boolean, val memberPackages: Set<String>)

internal data class ModuleUpdateWords(val title: String, val text: String) {
    companion object {
        fun build(updates: List<ModuleUpdate>, getText: (Int, List<Any>) -> String): ModuleUpdateWords {
            val only = updates.singleOrNull() ?: return ModuleUpdateWords(
                getText(R.string.modules_updated_many_title, listOf(updates.size)),
                getText(R.string.modules_updated_many_text, listOf(updates.map { it.label }.toAndList())),
            )
            return if (only.isOff) {
                ModuleUpdateWords(getText(R.string.modules_updated_off_title, listOf(only.label)), getText(R.string.modules_updated_off_text, emptyList()))
            } else {
                ModuleUpdateWords(getText(R.string.modules_updated_title, listOf(only.label)), getText(R.string.modules_updated_text, emptyList()))
            }
        }
    }
}

internal fun toModuleUpdates(installed: List<InstalledModule>, notices: Map<String, NoticeKind>): List<ModuleUpdate> =
    findModuleSection(installed).orEmpty().mapNotNull { row ->
        val waiting = row.members.map { it.candidate.packageName }.filterTo(linkedSetOf()) { it in notices }
        if (waiting.isEmpty()) return@mapNotNull null
        ModuleUpdate(row.packageName, row.label, notices[row.packageName] == NoticeKind.Known.MODULE_OFF_AFTER_UPDATE, waiting)
    }

internal fun BrokerApp.listModuleUpdates(): List<ModuleUpdate> = toModuleUpdates(modules.listInstalled(), notices.listModuleUpdates())

internal fun findModulesToCheckRoute(app: BrokerApp): Route = when (val blocked = app.listBlockedModules().singleOrNull()) {
    null -> findModuleUpdatesRoute(app.listModuleUpdates())
    else -> if (app.listModuleUpdates().isEmpty()) Route.Module(blocked.packageName) else Route.Settings
}

internal fun findModuleUpdatesRoute(updates: List<ModuleUpdate>): Route =
    updates.singleOrNull()?.let { Route.Module(it.packageName) } ?: Route.Settings
