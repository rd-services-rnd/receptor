package app.receptor.broker.modules

import app.receptor.broker.BrokerApp
import app.receptor.broker.notify.BrokerNotifications
import app.receptor.broker.ui.screens.module.ModuleUpdate
import app.receptor.broker.ui.screens.module.listModuleUpdates
import receptor.core.modules.ModuleStatus
import receptor.core.prefs.NoticeKind

internal fun toModuleUpdateNotices(installed: List<InstalledModule>, known: Map<String, NoticeKind>): Map<String, NoticeKind.Known> =
    buildMap {
        for (module in installed) {
            if (module.status !is ModuleStatus.NeedsReapproval) continue
            val packageName = module.candidate.packageName
            val wasOffAfterUpdate = module.wasJustTurnedOff || known[packageName] == NoticeKind.Known.MODULE_OFF_AFTER_UPDATE
            when {
                module.isApproved && module.effectiveInterfaces.isNotEmpty() -> put(packageName, NoticeKind.Known.MODULE_UPDATED)
                module.isApproved || wasOffAfterUpdate -> put(packageName, NoticeKind.Known.MODULE_OFF_AFTER_UPDATE)
            }
        }
    }

internal fun BrokerApp.refreshModuleUpdateNotices() {
    val installed = modules.listInstalled()
    if (installed.isEmpty()) return BrokerNotifications.clearModuleUpdates(this)
    val known = notices.listModuleUpdates()
    val current = toModuleUpdateNotices(installed, known)
    if (current == known) return
    notices.replaceModuleUpdates(current)
    val hasNews = current.any { (packageName, kind) -> known[packageName] != kind }
    if (hasNews) BrokerNotifications.showModuleUpdates(this, listModuleUpdates()) else BrokerNotifications.clearModuleUpdates(this)
}

internal fun BrokerApp.dismissModuleUpdates(updates: List<ModuleUpdate>) {
    notices.dismissModuleUpdates(updates.flatMapTo(mutableSetOf()) { it.memberPackages })
    BrokerNotifications.clearModuleUpdates(this)
}
