package app.receptor.broker.modules

import app.receptor.broker.BrokerApp

internal fun BrokerApp.onInstalledModulesChanged() {
    codeSandboxes.closeObsolete()
    codeEgress.closeObsolete()
    moduleClient.onModulesChanged()
    places.refresh()
    screen.refreshWatch()
    texts.refreshWatch()
    refreshModuleUpdateNotices()
    refreshModulesOffWithOther()
    changed()
}
