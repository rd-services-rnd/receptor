package app.receptor.broker.connection

import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.abilities.CallGrantRequests
import app.receptor.broker.activity.DashboardActivity
import app.receptor.broker.notify.toAuditDetail
import app.receptor.broker.remote.DashboardHealth
import app.receptor.broker.phone.SharedContents
import app.receptor.broker.remote.Links
import app.receptor.broker.sandbox.EgressRpc
import receptor.core.wire.ConnectionReport
import kotlinx.serialization.json.JsonObject
import receptor.core.files.AppFolders
import receptor.core.sandbox.SandboxSlot
import receptor.core.wire.WaitingReply
import receptor.core.activity.ActivityItem
import receptor.core.activity.ActivitySubject
import receptor.core.files.LinkKind
import receptor.core.audit.ActivityPage
import receptor.core.audit.AgentCalls
import receptor.core.audit.AuditAction
import receptor.core.audit.ExecAuditDetail
import receptor.core.audit.RuntimeReportActor
import receptor.core.cli.Caller
import receptor.core.cli.CommandFailure
import receptor.core.mcp.ToolRefusalText
import receptor.core.wire.FileReply
import receptor.core.wire.FrontHomesReply
import receptor.core.files.AppStorage
import receptor.core.files.FrontHome
import receptor.core.sandbox.SandboxAssignment
import kotlinx.serialization.json.JsonNull
import receptor.core.wire.ToolRecordReply
import receptor.core.policy.RuntimeTaint
import receptor.core.mcp.ToolName
import receptor.core.mcp.ReceptorCommandLine
import receptor.core.audit.StoredAuditDetail
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.ReceptorJson
import receptor.core.auth.AuthReply
import receptor.core.auth.AuthorizeReply
import receptor.core.mcp.Principal
import receptor.core.wire.GatewayReads
import receptor.core.wire.BrokerRequest
import receptor.core.wire.CallGrantReply
import receptor.core.wire.PeerInstance
import receptor.core.wire.RuntimeHeartbeat

class BrokerRpc internal constructor(
    private val app: BrokerApp,
    private val front: PeerInstance,
    private val linkPorts: LinkServePorts,
    private val recordHeartbeatAndAnswer: (RuntimeHeartbeat) -> JsonObject,
) {
    constructor(app: BrokerApp, front: PeerInstance) : this(
        app = app,
        front = front,
        linkPorts = LinkServePorts.forApp(app),
        recordHeartbeatAndAnswer = { report -> recordHeartbeatAndAnswer(app, report) },
    )

    internal class LinkServePorts(
        val open: (token: String, kind: LinkKind.Known, consume: Boolean, canServe: (Links.Link) -> Boolean) -> Links.Link?,
        val isHeld: (Links.Link) -> Boolean,
        val recordRefusedDownload: (Links.Link) -> Unit,
        val appFolders: AppFolders,
        val listCurrentSandboxes: (SandboxSlot) -> Map<String, SandboxAssignment>,
        val recordDownload: (link: Links.Link, path: String) -> Unit,
        val findContentStamp: suspend (path: String, sandbox: FileReply.Sandbox?) -> String?,
    ) {
        companion object {
            fun forApp(app: BrokerApp) = LinkServePorts(
                open = { token, kind, consume, canServe -> app.links.open(token, kind, consume, canServe) },
                isHeld = app.heldLinks::isHeld,
                recordRefusedDownload = app.heldLinks::recordRefusedDownload,
                appFolders = app.appFolders,
                listCurrentSandboxes = app.sandboxes::listCurrent,
                recordDownload = { link, path ->
                    val entry = app.audit.record(link.connectionId, AuditAction.FILES_DOWNLOAD, path)
                    app.activityReferences.add(entry, ActivitySubject(ActivityItem.File(path, link.contentStamp), link.id))
                    app.changed()
                },
                findContentStamp = SharedContents(app)::findStamp,
            )
        }
    }

    private companion object {
        fun recordHeartbeatAndAnswer(app: BrokerApp, report: RuntimeHeartbeat): JsonObject {
            app.shellHeartbeats.record(report)
            app.shell.heard(report)
            app.shell.recordIfLate(report)
            app.sandboxes.requestPendingStops()
            report.ready?.let(app.auth::recordCollected)?.let { collected ->
                collected.forEach(app.sharedFiles.owner::recordCollected)
                app.connectedNotice.tell(collected)
            }
            return kotlinx.serialization.json.buildJsonObject {
                put(RuntimeHeartbeat.OPEN_KEY, JsonPrimitive(!app.access.isPaused()))
                val ended = app.auth.acknowledgeAndListEnded(report.ended)
                if (ended.isNotEmpty()) put(ConnectionReport.ENDED.key, ConnectionReport.ENDED.build(ended))
                put(FrontHomesReply.CONNECTIONS, FrontHomesReply.build(app.auth.connections().map { it.id }))
                app.access.closedReason(app.prefs.ownerName)?.let { put("reason", JsonPrimitive(it)) }
                app.prefs.hostedGiveUpSeenAtMs?.let { put(receptor.core.wire.HostedGiveUpReport.SEEN_AT, JsonPrimitive(it.toString())) }
            }
        }
    }

    suspend fun call(request: BrokerRequest): JsonElement {
        val json = ReceptorJson
        return when (request) {
            is BrokerRequest.Register -> json.encodeToJsonElement(AuthReply.serializer(), app.auth.register(request.metadata, request.source))
            is BrokerRequest.Authorize -> json.encodeToJsonElement(AuthorizeReply.serializer(),
                app.auth.authorize(request.params, request.clientMetadata, request.issuer, request.resource, request.source))
            is BrokerRequest.Poll -> json.encodeToJsonElement(AuthorizeReply.serializer(), app.auth.poll(request.pendingId, request.issuer))
            is BrokerRequest.Token -> {
                val reply = json.encodeToJsonElement(AuthReply.serializer(), app.auth.token(request.form, request.basic, request.resource))
                app.changed()
                reply
            }
            BrokerRequest.Available -> JsonPrimitive(app.auth.available())
            is BrokerRequest.Waiting -> WaitingReply.toWire(app.approvals.waitingFor(request.connection, request.callId))
            is BrokerRequest.Summary -> app.calls.take(request.call)?.let { c ->
                kotlinx.serialization.json.buildJsonObject {
                    put("asked", JsonPrimitive(c.asked))
                    put("owner", JsonPrimitive(app.prefs.ownerName))
                    put("steps", kotlinx.serialization.json.JsonArray(c.steps.map { st ->
                        kotlinx.serialization.json.buildJsonObject {
                            put("ok", JsonPrimitive(st.ok)); put("command", JsonPrimitive(st.command))
                            st.reason?.let { put("reason", JsonPrimitive(it)) }
                        }
                    }))
                }
            } ?: kotlinx.serialization.json.JsonNull
            BrokerRequest.ApprovalSupport -> JsonPrimitive(receptor.core.gateway.GatewayApproval.HEADER)
            BrokerRequest.GatewaySupport -> JsonPrimitive(receptor.core.gateway.DeviceSet.VERSION)
            is BrokerRequest.GatewayReads -> {
                val connection = app.auth.connectionForGrant(request.grant) ?: return JsonNull
                val reads = GatewayReads.markSourceAndRead(app.localFront.instance, app.sessions, connection.id, request)
                json.encodeToJsonElement(GatewayReads.serializer(), reads)
            }
            is BrokerRequest.Check -> {
                val principal = if (request.isDirect) {
                    val origin = app.prefs.findDirectOrigin() ?: return JsonNull
                    if (request.resource != "${origin.base}/mcp") return JsonNull
                    app.auth.checkDirect(request.token, request.resource)?.takeUnless { app.agentPauses.isPaused(it.connectionId) }
                } else app.auth.check(request.token, request.resource)
                principal?.let { json.encodeToJsonElement(Principal.serializer(), it) } ?: JsonNull
            }
            is BrokerRequest.Audit -> {
                val actor = reportActor(request)
                val refusal = if (ToolName.find(request.tool) == ToolName.EXEC) findExecPauseRefusal(actor, request) else findViewRefusal(actor, request)
                refusal?.let {
                    app.audit.recordFromRuntime(actor, request.tool, request.detail, "${ExecAuditDetail.REFUSED_PREFIX}${refusal.reason}")
                    app.changed()
                    return ToolRecordReply.Refused(ToolRefusalText.build(refusal)).toWire()
                }
                synchronized(app.agentPauses) {
                    if (!app.agentPauses.isPaused(actor)) markTaintFromRuntime(actor, request)
                }
                app.audit.recordFromRuntime(actor, request.tool, request.detail, request.outcome)
                if (AgentCalls.isRecordedCall(ToolName.find(request.tool), request.outcome)) {
                    app.auth.recordCallUse(actor)?.let(app.sharedFiles.owner::recordCollected)
                    app.connectedNotice.clearOnceUsed(actor)
                }
                app.changed()
                ToolRecordReply.Recorded.toWire()
            }
            is BrokerRequest.Share -> serveLink(request.token, LinkKind.Known.SHARE, request.claim, linkPorts.recordRefusedDownload) { link, path, sandbox, home ->
                if (link.contentStamp != null && linkPorts.findContentStamp(path, sandbox) != link.contentStamp) return JsonNull
                if (request.claim) linkPorts.recordDownload(link, path)
                FileReply.buildShare(path, sandbox, home)
            }
            is BrokerRequest.Upload -> serveLink(request.token, LinkKind.Known.UPLOAD, request.claim, onHeld = {}) { link, path, sandbox, home ->
                FileReply.buildUpload(path, link.maxBytes, sandbox, home)
            }
            is BrokerRequest.Uploaded -> {
                val entry = app.audit.record(reportActor(request), AuditAction.FILES_UPLOAD, "${request.path} (${request.bytes} bytes)")
                app.links.find(request.token)?.let { link ->
                    app.activityReferences.add(entry, ActivitySubject(request.path?.let { ActivityItem.File(it) }, link.id))
                }
                app.changed()
                JsonPrimitive(true)
            }
            is BrokerRequest.NextTrigger -> {
                kotlinx.serialization.json.JsonArray(app.triggers.next(request.timeoutMs, front).map { it.toJson() })
            }
            is BrokerRequest.TriggerResult ->
                JsonPrimitive(app.triggers.recordResult(request.runId, front, request.detail, request.outcome))
            is BrokerRequest.CreateGrant -> {
                app.sandboxUsages.readFullRefusal(request.connectionGrant)?.let { return CallGrantReply.buildRefused(it).toWire() }
                synchronized(app.agentPauses) { CallGrantRequests.create(app, front, request).toWire() }
            }
            is BrokerRequest.ExtendGrant -> JsonPrimitive(app.callGrants.extend(request.grant, front, request.lifetimeMs))
            is BrokerRequest.EndGrant -> {
                app.callGrants.delete(request.grant)
                app.triggers.markScriptEnded(request.grant)
                JsonPrimitive(true)
            }
            is BrokerRequest.UsageLimit -> {
                val detail = request.limit.toAuditDetail()
                app.audit.record("system", AuditAction.GATEWAY_USAGE_LIMIT, detail)
                app.notices.addUsageLimit(detail)
                JsonPrimitive(true)
            }
            is BrokerRequest.LinkCode -> {
                app.shell.handleLinkCode(request.code)
                JsonPrimitive(true)
            }
            is BrokerRequest.UpdateFeed -> {
                app.feedUpdates.handleFeed(request.result)
                JsonPrimitive(true)
            }
            is BrokerRequest.Narrow -> app.relays.verifyAndApply(request.phoneId, request.signed).toWire()
            is BrokerRequest.Activity -> json.encodeToJsonElement(ActivityPage.serializer(), DashboardActivity.listPage(app, request.page))
            is BrokerRequest.EgressPolicy -> EgressRpc.policy(app, request)
            is BrokerRequest.EgressAsk -> EgressRpc.ask(app, request)
            is BrokerRequest.EgressReport -> EgressRpc.report(app, request)
            BrokerRequest.ConnectionHealthRead -> DashboardHealth(app).getPage().toJson()
            is BrokerRequest.Heartbeat -> recordHeartbeatAndAnswer(request.report)
        }
    }

    private fun findExecPauseRefusal(actor: String, request: BrokerRequest.Audit): CommandFailure? {
        if (request.outcome !in setOf(ExecAuditDetail.STARTED, ExecAuditDetail.JOB_STARTING, ExecAuditDetail.REFUSED_WITHOUT_SHELL)) return null
        if (!app.agentPauses.isPaused(actor)) return null
        val connection = app.auth.connection(actor) ?: return null
        val detail = StoredAuditDetail.parse(request.detail, BrokerLog::recordFailure)
        val line = detail.findPrimitiveContent(ExecAuditDetail.COMMAND)?.let(ReceptorCommandLine::parse)
        if (request.outcome == ExecAuditDetail.STARTED && line is ReceptorCommandLine.Accepted) return null
        return app.policy.findAgentPauseRefusal(Caller(connection.id, connection.name, request.grant.orEmpty()))
    }

    private inline fun serveLink(
        token: String,
        kind: LinkKind.Known,
        claim: Boolean,
        onHeld: (Links.Link) -> Unit,
        reply: (Links.Link, String, FileReply.Sandbox?, FrontHome?) -> JsonElement,
    ): JsonElement {
        var sandbox: FileReply.Sandbox? = null
        var frontHome: FrontHome? = null
        var resolvedPath: String? = null
        var heldLink: Links.Link? = null
        val link = linkPorts.open(token, kind, claim) {
            val home = FrontHome.find(it.connectionId)
            val path = it.path
            if (linkPorts.isHeld(it)) {
                heldLink = it
                return@open false
            }
            when (val storage = linkPorts.appFolders.find(path)) {
                AppStorage.Elsewhere -> if (it.sandboxAssignment == null) {
                    resolvedPath = path
                    true
                } else {
                    false
                }
                AppStorage.Front -> {
                    if (home == null || it.sandboxAssignment != null || !linkPorts.appFolders.isInsideFrontHome(path, home)) return@open false
                    frontHome = home
                    resolvedPath = path
                    true
                }
                is AppStorage.Sandbox -> {
                    val assignment = linkPorts.listCurrentSandboxes(storage.slot)[it.connectionId]
                    if (assignment == null || assignment.id != it.sandboxAssignment) return@open false
                    sandbox = FileReply.Sandbox(storage.slot, assignment.id)
                    resolvedPath = path
                    true
                }
            }
        } ?: run {
            heldLink?.let(onHeld)
            return JsonNull
        }
        return reply(link, resolvedPath ?: link.path, sandbox, frontHome)
    }

    private suspend fun findViewRefusal(actor: String, request: BrokerRequest.Audit): CommandFailure? {
        if (actor == RuntimeReportActor.UNATTRIBUTED || ToolName.find(request.tool) != ToolName.VIEW) return null
        val connection = app.auth.connections().firstOrNull { it.id == actor } ?: return null
        return app.policy.admitView(Caller(connection.id, connection.name, request.grant.orEmpty()), request.detail)
    }

    private fun markTaintFromRuntime(actor: String, request: BrokerRequest.Audit) {
        if (actor == RuntimeReportActor.UNATTRIBUTED) return
        RuntimeTaint.markFromReport(app.sessions, actor, ToolName.find(request.tool), request.detail, request.outcome, front) { BrokerLog.recordFailure(it) }
    }

    private fun reportActor(request: BrokerRequest) = RuntimeReportActor.resolveActor(
        request,
        findConnectionIdForGrant = app.auth::findConnectionIdForGrantEvenWhenClosed,
        findConnectionIdForLink = { app.links.find(it)?.connectionId },
    )
}
