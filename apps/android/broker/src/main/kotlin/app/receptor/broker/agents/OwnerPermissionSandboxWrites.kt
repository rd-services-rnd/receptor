package app.receptor.broker.agents

import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.apps.appInfoIntent
import app.receptor.broker.apps.openIntent
import app.receptor.broker.notify.BrokerNotifications
import app.receptor.broker.sandbox.SandboxLeaving
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditActor
import receptor.core.auth.Connection
import receptor.core.policy.AgentChange
import receptor.core.policy.AgentPlan
import receptor.core.policy.AgentRecord
import receptor.core.policy.CodeAccess
import receptor.core.policy.ModeText
import receptor.core.policy.ModeView
import receptor.core.sandbox.SandboxPlan

internal object OwnerPermissionSandboxWrites {
    fun buildWrites(
        app: BrokerApp,
        connection: Connection,
        saveRecordIfUnchanged: (AgentRecord, AgentRecord) -> Boolean,
        stopsPrograms: (AgentRecord) -> Boolean,
    ) = OwnerPermissionWrites(
        findRecord = { OwnerPermissions.findAgent(app, connection.id) },
        saveRecordIfUnchanged = saveRecordIfUnchanged,
        recordModeSet = { from, to -> recordModeSet(app, connection, from, to) },
        recordSingle = { single, plan -> recordSingle(app, connection, single, plan) },
        afterWrite = {
            BrokerNotifications.clearAccessCheckIn(app, connection.id)
            afterWrite(app)
        },
        stopsPrograms = stopsPrograms,
        sandbox = buildSandboxSteps(app, connection),
        closeEgress = { closeEgress(app, connection.id) },
        recordFailure = BrokerLog::recordFailure,
    )

    private fun closeEgress(app: BrokerApp, connectionId: String) {
        app.sandboxes.findOwn(connectionId)?.takeIf { !it.slot.hasInternet }?.let(app.shell.sandbox::closeEgress)
    }

    private fun buildSandboxSteps(app: BrokerApp, connection: Connection) = object : AgentSandboxSteps {
        override fun hasSandbox(): Boolean = app.sandboxes.findOwn(connection.id) != null

        override fun isSetupRunning(): Boolean = app.sandboxSetups.isRunning(connection.id)

        override fun getPlan(code: CodeAccess): SandboxPlan = app.sandboxes.getPlan(connection.id, code)

        override fun startSetup(plan: SandboxPlan.Ready, write: AgentWrite) {
            app.sandboxSetups.start(connection.id, plan, write)
        }

        override fun cancelSetup() = app.sandboxSetups.cancel(connection.id)

        override fun leave(keepsFiles: Boolean, write: AgentWrite) = buildLeaving(app, connection.name).leave(connection.id, keepsFiles, write)
    }

    fun buildLeaving(app: BrokerApp, agentName: String) = SandboxLeaving(app.sandboxes) { _, slot ->
        if (slot !in app.peers.listInstalledSandboxes()) {
            app.sandboxes.endUninstall(slot)
        } else {
            app.audit.record(AuditActor.OWNER, AuditAction.SANDBOX_DELETE, "$agentName: ${slot.key}", "requested")
            if (!openIntent(app, appInfoIntent(app, slot.packageName))) app.sandboxes.endUninstall(slot)
        }
        app.changed()
    }

    private fun recordModeSet(app: BrokerApp, connection: Connection, from: ModeView, to: ModeView) {
        app.audit.record(AuditActor.OWNER, AuditAction.MODE_SET, ModeText.toModeSetDetail(connection.name, from, to))
    }

    private fun recordSingle(app: BrokerApp, connection: Connection, single: AgentChange.Single, plan: AgentPlan) {
        AgentSettingRecords.list(connection.name, single, plan).forEach { app.audit.record(AuditActor.OWNER, it.action, it.detail, it.outcome) }
    }

    fun afterWrite(app: BrokerApp) {
        app.places.invalidate()
        app.sandboxes.applyModes()
        app.changed()
    }
}
