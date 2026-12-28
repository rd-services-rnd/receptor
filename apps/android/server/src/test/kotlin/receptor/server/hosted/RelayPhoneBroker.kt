package receptor.server.hosted

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.Clock
import receptor.core.FailureRecorder
import receptor.core.ReceptorJson
import receptor.core.audit.ActivityPage
import receptor.core.audit.ActivityPageRequest
import receptor.core.audit.AgentCalls
import receptor.core.audit.AuditActor
import receptor.core.audit.AuditLog
import receptor.core.audit.MemoryAuditStore
import receptor.core.auth.AuthServer
import receptor.core.auth.MemoryOAuthStore
import receptor.core.auth.PairingWindow
import receptor.core.auth.PendingAuthorization
import receptor.core.auth.hostedRef
import receptor.core.cli.PausedText
import receptor.core.cli.Reason
import receptor.core.connection.ConnectionHealth
import receptor.core.connection.ConnectionHealthPage
import receptor.core.connection.SignInHealth
import receptor.core.gateway.DeviceSet
import receptor.core.gateway.GatewayApproval
import receptor.core.mcp.Principal
import receptor.core.mcp.ToolName
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentRecord
import receptor.core.policy.Sessions
import receptor.core.prefs.OwnerName
import receptor.core.remote.NarrowResult
import receptor.core.remote.RelayNarrowKey
import receptor.core.remote.RemoteNarrowing
import receptor.core.remote.RemoteNarrowingCheck
import receptor.core.remote.StoredRemoteSeq
import receptor.core.testIds
import receptor.core.wire.BrokerRequest
import receptor.core.wire.CallGrantReply
import receptor.core.wire.ExecMode
import receptor.core.wire.GatewayReads
import receptor.core.wire.RuntimeInstance
import receptor.server.broker.BrokerCalls
import receptor.server.broker.BrokerTransport
import receptor.server.mcp.CallGrantIssuer
import receptor.server.mcp.RecordingCallGrants
import receptor.server.mcp.ToolAudit
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

internal class RelayPhoneBroker(
    private val narrowKey: RelayNarrowKey,
    private val report: (RelayPhoneEvent) -> Unit,
    private val recordFailure: FailureRecorder,
) : ToolAudit, CallGrantIssuer {
    enum class OwnerAnswer { APPROVE, DECLINE, HOLD }

    private val clock = Clock(System::currentTimeMillis)
    private val ids = testIds()
    private val instance = RuntimeInstance.parse(ids.short(6))
    private val entries = MemoryAuditStore()
    private val audit = AuditLog(entries, clock)
    private val sessions = Sessions(clock)
    private val grants = RecordingCallGrants()
    private val pausedAgents = ConcurrentHashMap.newKeySet<String>()
    private val waiting = mutableListOf<String>()
    private var ownerAnswer = OwnerAnswer.APPROVE
    private var lastApplied: StoredRemoteSeq = StoredRemoteSeq.NoneApplied

    @Volatile var isPaused = false
        private set

    val auth = AuthServer(
        MemoryOAuthStore(), clock, onPending = ::receive,
        gate = { if (isPaused) PausedText.buildReceptorPaused(OwnerName.DEFAULT) else null },
        log = { action, detail, outcome -> audit.record(AuditActor.SYSTEM, action, detail, outcome) },
        ids = ids, recordInputFailure = recordFailure, pairing = PairingWindow(clock), findExecMode = { ExecMode.SHELL },
    )

    val deviceSets = BrokerCalls(BrokerTransport { method, params, _ -> answer(BrokerRequest.parse(method.key, params)) }, recordFailure)

    private fun answer(request: BrokerRequest): JsonElement = when (request) {
        BrokerRequest.ApprovalSupport -> JsonPrimitive(GatewayApproval.HEADER)
        BrokerRequest.GatewaySupport -> JsonPrimitive(DeviceSet.VERSION)
        is BrokerRequest.GatewayReads -> {
            val connection = requireNotNull(auth.connectionForGrant(request.grant)) { "No connection for this grant" }
            ReceptorJson.encodeToJsonElement(GatewayReads.serializer(), GatewayReads.markSourceAndRead(instance, sessions, connection.id, request))
        }
        else -> error("The relay phone answers no such broker request")
    }

    @Synchronized
    private fun receive(pending: PendingAuthorization) {
        report(RelayPhoneEvent.Request(pending.clientName, pending.match.answer))
        waiting += pending.id
        decideWaiting()
    }

    @Synchronized
    fun answerRequests(answer: OwnerAnswer) {
        ownerAnswer = answer
        decideWaiting()
    }

    private fun decideWaiting() {
        if (ownerAnswer == OwnerAnswer.HOLD) return
        waiting.forEach { auth.decide(it, approve = ownerAnswer == OwnerAnswer.APPROVE) }
        waiting.clear()
    }

    fun listRefs(): List<String> = auth.connections().map { it.hostedRef() }

    fun resume() {
        isPaused = false
    }

    @Synchronized
    fun verifyAndApply(request: BrokerRequest.Narrow): NarrowResult =
        when (val verdict = RemoteNarrowingCheck.check(request.signed, request.phoneId, narrowKey, lastApplied)) {
            is RemoteNarrowingCheck.Verdict.Refuse -> {
                recordFailure(verdict.refusal.logEvent)
                NarrowResult.REFUSED
            }
            is RemoteNarrowingCheck.Verdict.Apply -> {
                lastApplied = StoredRemoteSeq.Applied(verdict.seq)
                apply(verdict.narrowing)
                report(RelayPhoneEvent.Narrowed(verdict.narrowing))
                NarrowResult.APPLIED
            }
        }

    private fun apply(narrowing: RemoteNarrowing) = when (narrowing) {
        RemoteNarrowing.Pause -> {
            isPaused = true
            recordNarrowing(narrowing, "ok")
        }
        is RemoteNarrowing.PauseAgent -> applyToConnection(narrowing) { pausedAgents.add(it) }
        is RemoteNarrowing.RevokeConnection -> applyToConnection(narrowing, ::disconnect)
        is RemoteNarrowing.SignOut -> auth.signOut(narrowing.ref.value)?.let(sessions::forget) ?: Unit
        RemoteNarrowing.DisconnectAll -> {
            auth.connections().forEach { disconnect(it.id) }
            recordNarrowing(narrowing, "ok")
        }
    }

    private fun applyToConnection(narrowing: RemoteNarrowing.ForConnection, change: (String) -> Unit) {
        val isFound = auth.applyToCurrentConnection(narrowing.ref.value) { change(it); true }
        recordNarrowing(narrowing, if (isFound) "ok" else RemoteNarrowing.NO_SUCH_CONNECTION_OUTCOME)
    }

    private fun recordNarrowing(narrowing: RemoteNarrowing, outcome: String) {
        audit.record(AuditActor.OWNER, narrowing.kind.auditAction, narrowing.toRefText(), outcome)
    }

    private fun disconnect(connectionId: String) {
        auth.revoke(connectionId)
        sessions.forget(connectionId)
        pausedAgents.remove(connectionId)
    }

    suspend fun readActivityPage(request: ActivityPageRequest): ActivityPage =
        ActivityPage.build(request, entries::listNewestBefore, stored = emptyMap(), riskEntries = emptyList(), isLogFromGenesis = true, recordFailure)

    suspend fun readConnectionHealth(): ConnectionHealthPage {
        val nowMs = clock.now()
        val dayStartMs = ConnectionHealthPage.toDayStartMs(nowMs, ZoneId.systemDefault())
        val facts = auth.connections().map {
            val signIn = SignInHealth.build(it, auth.isSignedIn(it.id), auth.findRefreshExpiresAt(it.id), nowMs)
            ConnectionHealth.Facts(it, AgentRecord.build(AgentMode.TRUSTED), it.id in pausedAgents, signIn)
        }
        return ConnectionHealthPage.build(facts, entries.listWithActionsSince(AgentCalls.ACTIONS, dayStartMs), dayStartMs)
    }

    override suspend fun record(principal: Principal, tool: ToolName, detail: String, outcome: String) {
        audit.recordFromRuntime(principal.connectionId, tool.key, detail, outcome)
        if (AgentCalls.isRecordedCall(tool, outcome)) auth.recordCallUse(principal.connectionId)
    }

    override suspend fun createCallGrant(principal: Principal, lifetimeMs: Long): CallGrantReply {
        if (principal.connectionId !in pausedAgents) return grants.createCallGrant(principal, lifetimeMs)
        return CallGrantReply.Refused(Reason.PAUSED, PausedText.buildAgentPaused(OwnerName.DEFAULT, principal.clientName))
    }

    override suspend fun extendCallGrant(grant: String, lifetimeMs: Long) = grants.extendCallGrant(grant, lifetimeMs)

    override suspend fun deleteCallGrant(grant: String) = grants.deleteCallGrant(grant)
}
