package app.receptor.broker.sandbox

import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.risk.SiteRules
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.audit.AuditAction
import receptor.core.audit.BoundedNetReport
import receptor.core.audit.NetBlockedDetail
import receptor.core.cli.CommandFailure
import receptor.core.net.EgressBlockReason
import receptor.core.net.EgressDecision
import receptor.core.net.EgressVerdict
import receptor.core.policy.InternetAccess
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxSlot
import receptor.core.wire.BrokerRequest
import receptor.core.wire.EgressAskOutcome
import receptor.core.wire.EgressAskReply
import receptor.core.wire.EgressPolicyReply

object EgressRpc {
    fun policy(app: BrokerApp, request: BrokerRequest.EgressPolicy): JsonElement {
        val active = findActiveAgent(app, request.slot, request.uid) ?: return EgressPolicyReply.CLOSED.toWire()
        val access = OwnerPermissions.findAgent(app, active.connectionId)?.settings?.internet ?: InternetAccess.OFF
        return EgressPolicyReply.build(
            access = access,
            allowed = app.prefs.allowedSites(),
            blocked = app.prefs.blockedSites(),
            assignment = active.assignment.id,
            owner = app.prefs.ownerName,
        ).toWire()
    }

    suspend fun ask(
        app: BrokerApp,
        request: BrokerRequest.EgressAsk,
        expected: SandboxAssignment? = null,
        isLeaseActive: () -> Boolean = { true },
    ): JsonElement {
        if (app.access.isPaused()) return EgressAskReply.build(EgressAskOutcome.PAUSED).toWire()
        val active = findActiveAgent(app, request.slot, request.uid)?.takeIf { (expected == null || it.assignment == expected) && isLeaseActive() }
            ?: return EgressAskReply.build(EgressAskOutcome.UNAVAILABLE).toWire()
        val access = OwnerPermissions.findAgent(app, active.connectionId)?.settings?.internet ?: InternetAccess.OFF
        val verdict = EgressDecision.decide(access, app.prefs.allowedSites(), app.prefs.blockedSites(), request.host, request.port)
        val outcome = when (verdict) {
            is EgressVerdict.Allowed -> EgressAskOutcome.ALLOWED
            is EgressVerdict.Blocked -> when (verdict.reason) {
                EgressBlockReason.ON_BLOCKED_LIST -> EgressAskOutcome.BLOCKED_LIST
                else -> EgressAskOutcome.UNAVAILABLE
            }
            is EgressVerdict.Ask -> {
                val connection = app.auth.connection(active.connectionId) ?: return EgressAskReply.build(EgressAskOutcome.UNAVAILABLE).toWire()
                val provenance = app.sessions.of(active.connectionId).buildWarning(connection.name)
                askWithinLimitOrUnavailable(app, active.connectionId) {
                    app.approvals.allowSite(
                        connectionId = active.connectionId,
                        who = connection.name,
                        pattern = verdict.suggested,
                        host = verdict.host,
                        port = verdict.port,
                        command = request.command,
                        provenance = provenance,
                        callId = request.callId,
                        onApproved = {
                            if (isLeaseActive()) SiteRules.approveRequest(app, active.connectionId, active.assignment, verdict)
                            else EgressAskOutcome.UNAVAILABLE
                        },
                    )
                }
            }
        }
        return EgressAskReply.build(outcome).toWire()
    }

    private suspend fun askWithinLimitOrUnavailable(app: BrokerApp, connectionId: String, ask: suspend () -> EgressAskOutcome): EgressAskOutcome = try {
        app.policy.askWithinLimit(connectionId, EgressAskOutcome::isMiss, ask)
    } catch (_: CommandFailure) {
        BrokerLog.recordFailure("Site request refused by the request limit")
        EgressAskOutcome.UNAVAILABLE
    }

    fun report(app: BrokerApp, request: BrokerRequest.EgressReport): JsonElement {
        val connectionId = findConnectionIdForReport(app, request.slot, request.payload.assignment) ?: return JsonPrimitive(false)
        val payload = request.payload
        val bounded = BoundedNetReport.build(payload.blocked, payload.reached, payload.reachedMore, payload.command)
        var recorded = false
        for (detail in bounded.reached) {
            app.audit.record(connectionId, AuditAction.NET_REACHED, detail.toJson(), "ok")
            recorded = true
        }
        for (item in bounded.blocked) {
            val reason = item.parsedReason ?: EgressBlockReason.NOT_ALLOWED
            val detail = NetBlockedDetail.build(item.host, item.port, reason, item.tries, item.cmd ?: payload.command)
            app.audit.record(connectionId, AuditAction.NET_BLOCKED, detail.toJson(), "refused: ${reason.key}")
            recorded = true
        }
        if (recorded) app.changed()
        return JsonPrimitive(true)
    }

    private data class ActiveAgent(val connectionId: String, val assignment: SandboxAssignment)

    private fun findActiveAgent(app: BrokerApp, slot: SandboxSlot, uid: Int): ActiveAgent? {
        if (app.access.isPaused()) return null
        return app.sandboxes.listCurrent(slot).entries.firstNotNullOfOrNull { (connectionId, assignment) ->
            if (assignment.uid != uid) return@firstNotNullOfOrNull null
            if (app.peers.find(uid) != assignment.peer) return@firstNotNullOfOrNull null
            if (app.agentPauses.isPaused(connectionId)) return@firstNotNullOfOrNull null
            ActiveAgent(connectionId, assignment)
        }
    }

    private fun findConnectionIdForReport(app: BrokerApp, slot: SandboxSlot, assignmentId: String): String? =
        app.sandboxes.findAuditOwner(slot, assignmentId, app.auth.connections().map { it.id })
}
