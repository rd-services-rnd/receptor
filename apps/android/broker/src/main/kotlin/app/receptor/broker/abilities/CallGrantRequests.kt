package app.receptor.broker.abilities

import app.receptor.broker.BrokerApp
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.modules.InstalledModules
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import receptor.core.modules.ModuleStatus
import receptor.core.policy.CodeAccess
import receptor.core.sandbox.NoSandbox
import receptor.core.wire.BrokerRequest
import receptor.core.wire.CallGrantReply
import receptor.core.wire.CallTarget
import receptor.core.wire.GrantPresenter
import receptor.core.wire.PeerInstance
import receptor.core.wire.Wire

object CallGrantRequests {
    fun create(app: BrokerApp, front: PeerInstance, request: BrokerRequest.CreateGrant): CallGrantReply {
        val connection = requireNotNull(app.auth.connectionForGrant(request.connectionGrant)) { "unknown or closed connection" }
        val code = OwnerPermissions.findAgent(app, connection.id)?.settings?.code ?: CodeAccess.NONE
        if (!code.runsCode || app.agentPauses.isPaused(connection.id)) {
            return CallGrantReply.Granted(createGrant(app, front, GrantPresenter.Instance(front), request), CallTarget.Receptor)
        }
        val sandbox = app.sandboxes.findOrAssign(connection.id)
        if (sandbox == null || (front == app.localFront && !app.codeSandboxes.canUse(sandbox))) {
            val modules = app.modules.takeIf { front == app.localFront }
            return buildSandboxRefusal(modules, app.prefs.ownerName, connection.name, sandbox?.slot?.packageName)
        }
        return CallGrantReply.Granted(createGrant(app, front, GrantPresenter.AnyInstanceOf(sandbox.peer, sandbox.id), request), CallTarget.Sandbox(sandbox.slot))
    }

    internal fun buildSandboxRefusal(modules: InstalledModules?, owner: String, agent: String, slotPackage: String?): CallGrantReply.Refused {
        val needsApproval = modules?.listInstalled().orEmpty().any {
            (it.candidate.packageName == Wire.FRONT_SHELL_PACKAGE || it.candidate.packageName == slotPackage) &&
                (it.status == ModuleStatus.Off || it.status is ModuleStatus.NeedsReapproval)
        }
        val failure = if (needsApproval) {
            Reasons.fail(Reason.NO_SANDBOX, "Code needs approval.", "$owner can approve Code in Receptor under Settings → Modules.")
        } else {
            NoSandbox.buildRefusal(owner, agent)
        }
        return CallGrantReply.buildRefused(failure)
    }

    private fun createGrant(app: BrokerApp, front: PeerInstance, presenter: GrantPresenter, request: BrokerRequest.CreateGrant): String =
        app.callGrants.createForLiveConnection(request.connectionGrant, front, presenter, request.lifetimeMs) { app.auth.connectionForGrant(it) != null }
}
