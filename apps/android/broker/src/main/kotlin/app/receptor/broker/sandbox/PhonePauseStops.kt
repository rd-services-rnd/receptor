package app.receptor.broker.sandbox

import app.receptor.broker.BrokerApp

internal fun BrokerApp.stopShellAndSandboxesWhilePaused() {
    if (!access.isPaused()) return
    shell.stop()
    stopEverySandboxWhilePaused()
}

internal fun BrokerApp.stopSandboxesPausedBeforeStart() {
    agentPauses.stopSandboxesOfPausedAgents()
    stopEverySandboxWhilePaused()
}

private fun BrokerApp.stopEverySandboxWhilePaused() {
    if (access.isPaused()) agentPauses.stopEverySandbox()
}
