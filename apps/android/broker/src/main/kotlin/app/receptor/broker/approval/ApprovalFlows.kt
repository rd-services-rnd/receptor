package app.receptor.broker.approval

import app.receptor.broker.approval.Approvals
import app.receptor.broker.BrokerLog
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.R
import receptor.core.approval.ApprovalAskResult
import receptor.core.approval.SignInReplyFacts
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditActor
import receptor.core.audit.SignInDetail
import receptor.core.auth.OAuthUriInput
import receptor.core.auth.PendingAuthorization
import receptor.core.auth.SignInAnswer
import receptor.core.auth.SignInPath
import receptor.core.auth.SignInTarget
import receptor.core.auth.SignInTitle
import receptor.core.cli.Description
import receptor.core.http.isLoopbackHost
import receptor.core.net.SitePattern
import receptor.core.policy.Answer
import receptor.core.policy.ModeView
import receptor.core.policy.RequestText
import receptor.core.wire.EgressAskOutcome

internal object ApprovalFlows {
    private const val TAILSCALE_PREFIX = "Tailscale: "
    private const val RECEPTOR_ADDRESS_PREFIX = "Your Receptor address: "
    private const val THIS_PHONE = "This phone"

    suspend fun signIn(
        hooks: ApprovalHooks,
        p: PendingAuthorization,
        ask: suspend (Approvals.Request) -> ApprovalAskResult<Approvals.Reply>,
    ) {
        val via = viaOf(p.issuer, p.path, hooks.receptorAddressHosts())
        val choices = hooks.signInChoices(p)
        val reconnect = p.reconnect?.let { current -> choices.singleOrNull { it.connection.grant == current.grant } }
        if (p.reconnect != null && reconnect == null) {
            hooks.decideSignIn(p.id, false, p.clientName, via, SignInTarget.NewAgent) {}
            return
        }
        val retry = reconnect?.let { hooks.findRetry(p) }
        val name = reconnect?.connection?.name ?: connectionName(hooks, p, via)
        val request = Approvals.Request(
            id = p.id,
            kind = Approvals.Kind.SIGN_IN,
            connectionId = "",
            who = name,
            title = p.addition?.let { it.toTitle(hooks.getString) } ?: reconnect?.takeIf { retry == null }?.let { "Reconnect $name · ${receptor.core.policy.ModeText.toTitle(it.record.view)}" }
                ?: SignInTitle.build(p.clientName, p.phoneName),
            band = null,
            description = null,
            action = "",
            provenance = null,
            why = null,
            timeoutMs = p.approvalDeadlineMs?.let { (it - hooks.nowMs()).coerceIn(0L, hooks.signInTimeoutMs) } ?: hooks.signInTimeoutMs,
            via = via,
            returnsTo = hostOf(p.redirectUri).orEmpty(),
            match = p.numberToMatch,
            clientName = p.clientName,
            replaceable = choices,
            isReconnect = reconnect != null && retry == null,
            offer = if (retry == null) hooks.findSignInOffer() else retry.offer,
            retry = retry,
            addition = p.addition,
            createdAt = hooks.nowMs(),
        )
        if (p.phoneName != null) {
            hooks.auditRecord(AuditActor.OWNER, AuditAction.SIGNIN, name, receptor.core.auth.SignInOutcome.REQUESTED.text)
        }
        val result = ask(request)
        val reply = result.reply
        val signed = reply.approved && reply.signature?.let { hooks.verifySignature(request.payload(), it) } == true
        val answer = SignInAnswer.decide(reply.approved, signed, p.numberToMatch, reply.pickedNumber)
        val kept = request.findReplaceable(reply.target)
        val isApproved = answer == SignInAnswer.Approved && (kept != null || (reconnect == null && reply.target == SignInTarget.NewAgent))
        val toOutcome = { isConnected: Boolean ->
            SignInReplyFacts(isConnected, answer, result.isAnsweredByOwner, result.isTimedOut).toOutcome().text
        }
        if (kept == null || retry != null) connectAgent(hooks, p, request, reply, isApproved, toOutcome)
        else reconnectAgent(hooks, p, request, kept, isApproved, toOutcome)
        hooks.onChanged()
    }

    private fun connectAgent(
        hooks: ApprovalHooks,
        p: PendingAuthorization,
        request: Approvals.Request,
        reply: Approvals.Reply,
        isApproved: Boolean,
        toOutcome: (Boolean) -> String,
    ) {
        val retry = request.retry
        val target = if (retry == null) SignInTarget.NewAgent else SignInTarget.Replace(retry.agent.connection.id)
        val connection = hooks.decideSignIn(p.id, isApproved, request.who, request.via, target) {
            hooks.saveAtSignIn(it, reply.mode, reply.excludedAbilities, emptySet())
        }
        if (connection != null) {
            if (retry != null) hooks.saveAtSignIn(connection, reply.mode, reply.excludedAbilities, retry.excluded - reply.excludedAbilities)
            hooks.recordSignInExclusions(connection, reply.excludedAbilities)
            hooks.applySandboxModes()
        }
        val detail = SignInDetail.build(request.who, p.clientId, ModeView.Named(reply.mode))
        hooks.auditRecord(AuditActor.OWNER, AuditAction.SIGNIN, detail, toOutcome(connection != null))
        if (connection == null) return
        request.offer?.takeIf { it.ability !in reply.excludedAbilities }?.let { hooks.turnOnAtSignIn(connection, it) }
        hooks.startSignInSandbox(connection, reply.mode)
    }

    private fun reconnectAgent(
        hooks: ApprovalHooks,
        p: PendingAuthorization,
        request: Approvals.Request,
        kept: OwnerPermissions.Agent,
        isApproved: Boolean,
        toOutcome: (Boolean) -> String,
    ) {
        val keptName = kept.connection.name
        val connection = hooks.decideSignIn(p.id, isApproved, keptName, request.via, SignInTarget.Replace(kept.connection.id)) {}
        val detail = SignInDetail.build(keptName, p.clientId, kept.record.view)
        hooks.auditRecord(AuditActor.OWNER, AuditAction.SIGNIN, detail, toOutcome(connection != null))
    }

    suspend fun askAllowSiteOnce(
        hooks: ApprovalHooks,
        connectionId: String,
        who: String,
        pattern: SitePattern,
        host: String,
        port: Int,
        command: String?,
        provenance: String?,
        callId: String?,
        onApproved: () -> EgressAskOutcome,
        ask: suspend (Approvals.Request) -> ApprovalAskResult<Approvals.Reply>,
        toAnswer: (Approvals.Request, ApprovalAskResult<Approvals.Reply>) -> Answer,
    ): EgressAskOutcome {
        val r = Approvals.Request(
            id = hooks.nextToken(),
            kind = Approvals.Kind.ALLOW_SITE,
            connectionId = connectionId,
            who = who,
            title = hooks.getString(R.string.approval_allow_site_title, listOf(who, pattern.canonical)),
            band = hooks.getString(R.string.approval_band_leaves_phone, emptyList()),
            description = Description(hooks.getString(R.string.approval_site_act, listOf(pattern.canonical)), listOf("Site" to (SitePattern.forTarget(host, port)?.canonical ?: "$host:$port"))),
            action = RequestText.toVisible(command.orEmpty()),
            provenance = provenance?.let(RequestText::toVisible),
            why = null,
            timeoutMs = hooks.confirmTimeoutMs,
            callId = callId.orEmpty(),
            sitePattern = pattern,
            createdAt = hooks.nowMs(),
        )
        val result = ask(r)
        val reply = result.reply
        val answer = toAnswer(r, result)
        val outcome = when {
            answer == Answer.APPROVED -> onApproved()
            reply.blockSite -> {
                hooks.blockSiteRule(pattern)
                EgressAskOutcome.BLOCKED_LIST
            }
            answer == Answer.NO_ANSWER -> {
                hooks.recordMissedNotice(r)
                hooks.notifyMissed(r)
                EgressAskOutcome.NO_ANSWER
            }
            answer == Answer.PAUSED -> EgressAskOutcome.PAUSED
            else -> EgressAskOutcome.DECLINED
        }
        if (reply.pause) hooks.pauseReceptor("a request")
        hooks.onChanged()
        return outcome
    }

    fun hostOf(uri: String): String? = OAuthUriInput.parse(uri, BrokerLog::recordFailure).receiver

    fun findRouteText(via: String, getText: (Int, List<Any>) -> String): String? = when {
        via.isEmpty() || via == THIS_PHONE || via.startsWith(RECEPTOR_ADDRESS_PREFIX) -> null
        via.startsWith(TAILSCALE_PREFIX) -> getText(R.string.approval_came_through_tailscale, emptyList())
        else -> getText(R.string.approval_came_through_host, listOf(via))
    }

    fun viaOf(issuer: String, path: SignInPath, receptorAddressHosts: Set<String>): String {
        val host = hostOf(issuer).orEmpty()
        return when {
            issuer.isEmpty() -> ""
            path == SignInPath.ThisPhone -> THIS_PHONE
            path is SignInPath.Tailnet -> TAILSCALE_PREFIX + if (isLoopbackHost(host)) path.peer else host
            path == SignInPath.ReceptorAddress -> RECEPTOR_ADDRESS_PREFIX + host
            issuer.startsWith("https://") && host.lowercase() in receptorAddressHosts -> RECEPTOR_ADDRESS_PREFIX + host
            else -> host
        }
    }

    private fun connectionName(hooks: ApprovalHooks, p: PendingAuthorization, via: String): String {
        val base = p.clientName
        val existing = hooks.existingConnectionNames()
        val candidate = when {
            base !in existing -> base
            via.startsWith(TAILSCALE_PREFIX) -> "$base · ${via.removePrefix(TAILSCALE_PREFIX).substringBefore('.')}"
            else -> base
        }
        var name = candidate
        var n = 2
        while (name in existing) name = "$candidate ${n++}"
        return name
    }
}
