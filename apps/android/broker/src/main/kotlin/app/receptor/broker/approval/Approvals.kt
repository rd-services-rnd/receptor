package app.receptor.broker.approval

import android.content.Context
import app.receptor.broker.R
import app.receptor.broker.activity.ReceptorAudit
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.approval.ApprovalFlows
import app.receptor.broker.approval.ApprovalHooks
import app.receptor.broker.approval.toRequestText
import app.receptor.broker.apps.AppAccess
import app.receptor.broker.storage.Prefs
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import receptor.core.abilities.AbilityId
import receptor.core.agents.PhoneAddition
import receptor.core.approval.ApprovalAskResult
import receptor.core.approval.ApprovalPool
import receptor.core.approval.ReplyFacts
import receptor.core.approval.WaitingMatch
import receptor.core.approval.WaitingRequest
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditActor
import receptor.core.auth.MatchNumber
import receptor.core.auth.PendingAuthorization
import receptor.core.auth.SignInPath
import receptor.core.auth.SignInTarget
import receptor.core.auth.hostedRef
import receptor.core.cli.Description
import receptor.core.connect.SetupEnding
import receptor.core.history.HistoryEvent
import receptor.core.history.RequestTrace
import receptor.core.net.SitePattern
import receptor.core.policy.AgentMode
import receptor.core.policy.Answer
import receptor.core.policy.ConfirmRequest
import receptor.core.policy.Confirmer
import receptor.core.policy.MessagingAct
import receptor.core.policy.Policy
import receptor.core.policy.RequestKind
import receptor.core.policy.RequestStep
import receptor.core.policy.RequestText
import receptor.core.policy.RequestTitle
import receptor.core.policy.RequestWarning
import receptor.core.wire.EgressAskOutcome

private const val REQUEST_POLL_MS = 200L

class Approvals internal constructor(private val hooks: ApprovalHooks) : Confirmer {
    constructor(context: Context) : this(ApprovalHooks.forBroker(context))

    enum class Kind(val opensOverLockScreen: Boolean, val hasAgentInTitle: Boolean) {
        SIGN_IN(false, true),
        OUTBOUND(true, true),
        ALWAYS(true, true),
        STEP(true, true),
        WORK_IN_APP(true, false),
        MESSAGING_ACT(true, true),
        ALLOW_SITE(true, true),
    }

    class Request(
        val id: String,
        val kind: Kind,
        val connectionId: String,
        val who: String,
        val title: String,
        val band: String?,
        val description: Description?,
        val action: String,
        val provenance: String?,
        val why: String?,
        val timeoutMs: Long,
        val startsCamera: Boolean = false,
        val match: MatchNumber? = null,
        val via: String = "",
        val returnsTo: String = "",
        val appPackage: String? = null,
        val appLabel: String? = null,
        val callId: String = "",
        val steps: List<RequestStep> = emptyList(),
        val messagingAct: MessagingAct? = null,
        val sitePattern: SitePattern? = null,
        val clientName: String = "",
        val isReconnect: Boolean = false,
        val replaceable: List<OwnerPermissions.Agent> = emptyList(),
        val offer: SignInOffer? = null,
        val retry: SignInRetry? = null,
        val addition: PhoneAddition? = null,
        val createdAt: Long = System.currentTimeMillis(),
        val answer: CompletableDeferred<Reply> = CompletableDeferred(),
    ) {
        fun payload(excludedAppAccess: Set<AppAccess> = emptySet()): ByteArray {
            val text = if (kind == Kind.WORK_IN_APP) {
                val excluded = AppAccess.entries.filter { it in excludedAppAccess }.joinToString(",")
                "$appPackage\n$excluded\n${signedText()}"
            } else signedText()
            return ApprovalKey.payload(id, connectionId, text, createdAt)
        }

        fun findReplaceable(target: SignInTarget?): OwnerPermissions.Agent? =
            (target as? SignInTarget.Replace)?.let { chosen -> replaceable.firstOrNull { it.connection.id == chosen.connectionId } }

        val act: String get() {
            if (steps.size > 1) return title.substringAfter(" wants to ").replaceFirstChar { it.uppercase() }
            val d = description ?: return title.substringAfter(" wants to ", title).replaceFirstChar { it.uppercase() }.removeSuffix("?")
            val to = d.fields.firstOrNull { it.first == "To" }?.second?.substringBefore(" +")
            return when {
                to != null -> "${d.title} to $to"
                else -> d.title
            }
        }
        fun signedText() = if (isReconnect) "$title ${replaceable.single().connection.hostedRef()}" else action.ifEmpty { listOfNotNull("$kind $who", addition?.signedText, offer?.signedText, retry?.agent?.connection?.hostedRef()).joinToString("\n") }
        val hasPrivateTitle get() = steps.isNotEmpty() || kind == Kind.STEP || kind == Kind.MESSAGING_ACT
        fun toPublicTitle(context: Context): String =
            if (hasPrivateTitle) context.getString(R.string.approval_title_private, who) else title
        val endsAt get() = createdAt + timeoutMs
        fun toWaitingTitle(getText: (Int, List<Any>) -> String): String =
            addition?.let { getText(R.string.home_add_phone_waiting, listOf(it.agentName)) } ?: getText(R.string.home_request_waiting, listOf(who))
        val waitingLine: String? get() = act.takeIf { addition == null }
    }

    data class Reply(
        val approved: Boolean,
        val mode: AgentMode = AgentMode.AT_SIGN_IN,
        val signature: ByteArray? = null,
        val pause: Boolean = false,
        val pickedNumber: String? = null,
        val isAgentPaused: Boolean = false,
        val excludedAbilities: Set<AbilityId> = emptySet(),
        val excludedAppAccess: Set<AppAccess> = emptySet(),
        val blockSite: Boolean = false,
        val target: SignInTarget = SignInTarget.NewAgent,
    )

    class Ended(val title: String, val who: String, val at: Long, val outcome: Outcome, val act: String = title, val kind: Kind? = null, val isAddition: Boolean = false) {
        enum class Outcome {
            RAN_OUT, APPROVED, WRONG_NUMBER, DECLINED;

            companion object {
                fun of(reply: Reply, isTimedOut: Boolean): Outcome = when {
                    isTimedOut -> RAN_OUT
                    reply.approved -> APPROVED
                    reply.pickedNumber != null -> WRONG_NUMBER
                    else -> DECLINED
                }
            }

            fun toSetupEnding(): SetupEnding? = when (this) {
                RAN_OUT -> SetupEnding.RAN_OUT
                WRONG_NUMBER -> SetupEnding.WRONG_NUMBER
                DECLINED -> SetupEnding.REFUSED
                APPROVED -> null
            }
        }
    }

    private val pool = ApprovalPool<Request, Reply, Ended>()
    private val siteAsks = ConcurrentHashMap<Pair<String, String>, CompletableDeferred<EgressAskOutcome>>()

    fun pending(): List<Request> = pool.pending()
    fun find(id: String): Request? = pool.find(id)
    fun findSignIn(isAskedBy: (clientName: String) -> Boolean = { true }): Request? =
        pool.pending().firstOrNull { it.kind == Kind.SIGN_IN && (it.addition != null || isAskedBy(it.clientName)) }
    fun closeUnanswered(id: String) = pool.closeUnanswered(id)
    fun isClosedByOwner(id: String): Boolean = pool.isClosedByOwner(id)
    fun ended(id: String): Ended? = pool.ended(id)
    fun findLastEndedSignIn(sinceMs: Long, isAskedBy: (who: String) -> Boolean): Ended? =
        pool.findLastEnded { it.kind == Kind.SIGN_IN && !it.isAddition && it.at >= sinceMs && isAskedBy(it.who) }
    fun anyWaiting(): Boolean = pool.anyOpen()

    fun waitingFor(connectionId: String, callId: String? = null): String? {
        val requests = pool.pending().map { WaitingRequest(it.connectionId, it.callId) }
        return if (WaitingMatch.isWaiting(requests, connectionId, callId)) {
            "waiting for ${hooks.ownerName()} to answer on the phone"
        } else {
            null
        }
    }

    suspend fun awaitNoWaitingRequestsBeforeActing(timeoutMs: Long): Boolean {
        val end = hooks.nowMs() + timeoutMs
        while (pool.anyOpen() || hooks.isScreenShowing()) {
            if (hooks.nowMs() > end) return false
            delay(REQUEST_POLL_MS)
        }
        return true
    }

    suspend fun signIn(p: PendingAuthorization) = ApprovalFlows.signIn(hooks, p, ::ask)

    override suspend fun confirm(request: ConfirmRequest): Answer = confirm(request, null, hooks.confirmTimeoutMs)

    internal suspend fun askToTypePin(request: ConfirmRequest, title: String): Answer =
        confirm(request, title, hooks.confirmTimeoutMs)

    private suspend fun confirm(request: ConfirmRequest, title: String?, timeoutMs: Long): Answer {
        val kind = when (request.kind) {
            RequestKind.OUTBOUND -> Kind.OUTBOUND
            RequestKind.ALWAYS -> Kind.ALWAYS
            RequestKind.STEP -> Kind.STEP
            RequestKind.MESSAGING_ACT -> Kind.MESSAGING_ACT
        }
        val shown = RequestText.toVisible(request)
        val r = Request(
            id = hooks.nextToken(),
            kind = kind,
            connectionId = request.connectionId,
            who = request.clientName,
            title = title ?: toTitle(RequestTitle.Confirmation(shown)),
            band = when (request.warning) {
                RequestWarning.LEAVES_PHONE -> hooks.getString(R.string.approval_band_leaves_phone, emptyList())
                RequestWarning.IRREVERSIBLE -> hooks.getString(R.string.approval_band_irreversible, emptyList())
                null -> null
            },
            description = shown.description,
            action = shown.action,
            provenance = shown.provenance,
            why = shown.why,
            timeoutMs = if (request.startsCamera) minOf(timeoutMs, receptor.core.policy.CameraSessions.APPROVAL_MS) else timeoutMs,
            startsCamera = request.startsCamera,
            callId = request.callId,
            steps = shown.steps,
            messagingAct = shown.messagingAct,
            createdAt = hooks.nowMs(),
        )
        hooks.markCallAsked(request.callId)
        val result = ask(r)
        val reply = result.reply
        val answer = toAnswer(r, result)
        val how = when (answer) {
            Answer.APPROVED -> "approved (fingerprint, sig ${ApprovalKey.short(reply.signature!!)})"
            Answer.DECLINED -> if (reply.approved) "declined (no valid fingerprint signature)" else "declined"
            Answer.NO_ANSWER -> "no answer"
            Answer.PAUSED -> "paused"
        }
        val auditTitle = if (request.messagingAct == null) r.title else toTitle(RequestTitle.Confirmation(shown.copy(messagingAct = null)))
        hooks.auditRecord(
            AuditActor.OWNER,
            AuditAction.CONFIRM,
            ReceptorAudit.requestDetail(request, auditTitle, r.id, r.act.takeIf { kind == Kind.OUTBOUND || kind == Kind.ALWAYS || kind == Kind.MESSAGING_ACT }),
            how,
        )
        if (answer == Answer.NO_ANSWER) {
            hooks.recordMissedNotice(r)
            hooks.notifyMissed(r)
        }
        if (reply.pause) hooks.pauseReceptor("a request")
        hooks.onChanged()
        return answer
    }

    suspend fun workInApp(
        connectionId: String,
        who: String,
        pkg: String,
        label: String,
        action: String,
        description: Description?,
        provenance: String?,
        callId: String = "",
    ): Answer {
        val shownLabel = RequestText.toVisible(label)
        val r = Request(
            id = hooks.nextToken(),
            kind = Kind.WORK_IN_APP,
            connectionId = connectionId,
            who = who,
            title = toTitle(RequestTitle.AppAllowance(shownLabel)),
            band = null,
            description = description?.let(RequestText::toVisible),
            action = RequestText.toVisible(action),
            provenance = provenance?.let(RequestText::toVisible),
            why = null,
            timeoutMs = hooks.confirmTimeoutMs,
            appPackage = pkg,
            appLabel = shownLabel,
            callId = callId,
            createdAt = hooks.nowMs(),
        )
        val result = ask(r)
        val reply = result.reply
        val answer = toAnswer(r, result)
        val excluded = reply.excludedAppAccess.takeIf { answer == Answer.APPROVED }.orEmpty()
        Prefs.AppRule.buildAfterAnswer(answer, hooks.nowMs())?.let { rule ->
            hooks.setAppRule(pkg, excluded.fold(rule) { current, access -> access.update(current, false) })
        }
        hooks.auditRecord(
            AuditActor.OWNER,
            AuditAction.APP_ALLOW,
            "$label ($pkg) for $who",
            when (answer) {
                Answer.NO_ANSWER -> "no answer"
                Answer.DECLINED -> "declined"
                Answer.PAUSED -> "paused"
                Answer.APPROVED -> "approved"
            },
        )
        excluded.forEach { access ->
            val title = hooks.getString(access.title, emptyList())
            hooks.auditRecord(AuditActor.OWNER, AuditAction.APP_ACCESS, hooks.getString(R.string.app_access_off, listOf(title, label)), "ok")
        }
        if (reply.pause) hooks.pauseReceptor("a request")
        hooks.onChanged()
        return answer
    }

    suspend fun allowSite(
        connectionId: String,
        who: String,
        pattern: SitePattern,
        host: String,
        port: Int,
        command: String?,
        provenance: String?,
        callId: String? = null,
        onApproved: () -> EgressAskOutcome,
    ): EgressAskOutcome {
        val key = connectionId to pattern.canonical
        val mine = CompletableDeferred<EgressAskOutcome>()
        val existing = siteAsks.putIfAbsent(key, mine)
        if (existing != null) return existing.await()
        return try {
            val outcome = ApprovalFlows.askAllowSiteOnce(hooks, connectionId, who, pattern, host, port, command, provenance, callId, onApproved, ::ask, ::toAnswer)
            mine.complete(outcome)
            outcome
        } finally {
            siteAsks.remove(key, mine)
            mine.complete(EgressAskOutcome.UNAVAILABLE)
        }
    }

    private fun toAnswer(request: Request, result: ApprovalAskResult<Reply>): Answer = ReplyFacts(
        isApproved = result.reply.approved,
        isSigned = result.reply.signature?.let { hooks.verifySignature(request.payload(result.reply.excludedAppAccess), it) } == true,
        isAnsweredByOwner = result.isAnsweredByOwner,
        isPauseAsked = result.reply.pause,
        isReceptorPaused = hooks.isReceptorPaused(),
        isAgentPaused = result.reply.isAgentPaused || hooks.isAgentPaused(request.connectionId),
    ).toAnswer()

    private fun toTitle(title: RequestTitle): String = title.toRequestText { resource, args ->
        hooks.getString(resource, args)
    }

    private suspend fun ask(request: Request): ApprovalAskResult<Reply> {
        var opened = false
        hooks.withAgentPauseLock {
            if (hooks.isAgentPaused(request.connectionId)) return@withAgentPauseLock
            if (!request.startsCamera) hooks.endCamera()
            openInPlaceOfEarlier(pool, request)
            opened = true
        }
        if (!opened) return ApprovalAskResult(Reply(false, isAgentPaused = true), isAnsweredByOwner = false, isTimedOut = false)
        val trace = coroutineContext[RequestTrace]
        trace?.work(HistoryEvent.Work.WAITING_FOR_APPROVAL)
        hooks.notifyRequest(request)
        hooks.onChanged()
        var timedReply: Reply? = null
        var result: ApprovalAskResult<Reply>? = null
        try {
            timedReply = withTimeoutOrNull(request.timeoutMs) { request.answer.await() }
        } finally {
            trace?.work(HistoryEvent.Work.RUNNING)
            result = pool.finishAsk(request.id, request, request.answer, timedReply, Reply(false)) { finished ->
                Ended(
                    request.title,
                    request.who,
                    request.createdAt,
                    Ended.Outcome.of(finished.reply, finished.isTimedOut),
                    request.act,
                    request.kind,
                    isAddition = request.addition != null,
                )
            }
            hooks.clearRequest(request.id)
            hooks.onChanged()
        }
        return result
    }

    fun answer(id: String, reply: Reply): Boolean = pool.answer(id, reply)

    fun endForPausedAgent(connectionId: String) {
        pool.endWhere({ it.connectionId == connectionId }, Reply(false, isAgentPaused = true), isByOwner = false)
    }

    fun denyAll() {
        hooks.endCamera()
        pool.endWhere({ true }, Reply(false), isByOwner = true)
    }

    companion object {
        const val SIGN_IN_TIMEOUT_MS = 3 * 60_000L
        const val CONFIRM_TIMEOUT_MS = Policy.ASK_TIMEOUT_MS

        fun hostOf(uri: String) = ApprovalFlows.hostOf(uri)

        fun viaOf(issuer: String, path: SignInPath, receptorAddressHosts: Set<String>): String =
            ApprovalFlows.viaOf(issuer, path, receptorAddressHosts)
    }
}
