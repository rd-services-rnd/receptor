package receptor.core.policy

import receptor.core.mcp.NoShell
import receptor.core.prefs.OwnerName

import receptor.core.cli.Reason
import receptor.core.catchAndRecordFailure
import receptor.core.Clock
import receptor.core.approval.AskLimit
import receptor.core.cli.Args
import receptor.core.cli.Call
import receptor.core.cli.CamPhoto
import receptor.core.cli.MediaCommand
import receptor.core.cli.Caller
import receptor.core.mcp.ToolName
import receptor.core.cli.CommandFailure
import receptor.core.cli.Description
import receptor.core.cli.Gate
import receptor.core.cli.Outbound
import receptor.core.cli.PausedText
import receptor.core.cli.Reasons
import receptor.core.cli.Tier
import receptor.core.wire.Peer
import receptor.core.wire.PeerInstance
import java.util.concurrent.ConcurrentHashMap

enum class RequestKind {
    OUTBOUND,
    ALWAYS,
    STEP,
    MESSAGING_ACT,
}

enum class RequestWarning {
    LEAVES_PHONE,
    IRREVERSIBLE,
}

data class ConfirmRequest(
    val connectionId: String,
    val clientName: String,
    val tier: Tier,
    val action: String,
    val provenance: String?,
    val kind: RequestKind = RequestKind.OUTBOUND,
    val description: Description? = null,
    val why: String? = null,
    val callId: String = "",
    val steps: List<RequestStep> = emptyList(),
    val viewPath: String? = null,
    val messagingAct: MessagingAct? = null,
    val startsCamera: Boolean = false,
) {
    val warning: RequestWarning? get() {
        val changes = steps.map { it.description }.ifEmpty { listOf(description) }.map { it?.change }
        return when {
            changes.any { it?.canBeUndone == false } -> RequestWarning.IRREVERSIBLE
            kind == RequestKind.STEP -> null
            changes.none { it == null } -> null
            kind == RequestKind.ALWAYS -> RequestWarning.IRREVERSIBLE
            else -> RequestWarning.LEAVES_PHONE
        }
    }
}

enum class Answer {
    APPROVED,
    DECLINED,
    NO_ANSWER,
    PAUSED,
    ;

    val isMiss: Boolean get() = this == DECLINED || this == NO_ANSWER
}

fun interface Confirmer {
    suspend fun confirm(request: ConfirmRequest): Answer
}

interface Settings {
    fun findAgentRecord(connectionId: String): AgentRecord? = null
    fun findAgent(connectionId: String): AgentSettings? = findAgentRecord(connectionId)?.settings
    fun isAgentPaused(connectionId: String): Boolean
    fun ability(call: Call): CommandFailure? = null
    fun prepareUnaskedNotice(call: Call, kind: Outbound): () -> Unit = {}
    val ownerName: String get() = OwnerName.DEFAULT
}

class Sessions(private val clock: Clock) {
    class State {
        @Volatile var transferProof: receptor.core.files.DeviceTransfer.Proof? = null
        @Volatile var lastTaint: Taint? = null
        @Volatile var localReads: Long = 0
        @Volatile var untrustedReads: Long = 0
        @Volatile var untrustedSeen: Long = 0
            private set
        val runningJobs: MutableMap<String, PeerInstance> = ConcurrentHashMap()
        private val hasUnseenReads get() = untrustedReads > untrustedSeen
        val tainted get() = hasUnseenReads || runningJobs.isNotEmpty()
        val askLimit = AskLimit()
        @Volatile var lastAnsweredAt: Long = 0

        data class TaintSnapshot(val untrustedReads: Long, val shown: Taint?)

        @Synchronized
        fun snapshotTaint(): TaintSnapshot {
            val shown = when {
                hasUnseenReads -> lastTaint
                runningJobs.isNotEmpty() -> Taint.RunningJob
                else -> null
            }
            return TaintSnapshot(untrustedReads, shown)
        }

        fun buildWarning(clientName: String): String? = snapshotTaint().shown?.buildWarning(clientName)

        @Synchronized
        fun markSeenUpTo(reads: Long) {
            if (reads > untrustedSeen) untrustedSeen = reads
        }
    }

    private val states = ConcurrentHashMap<String, State>()

    fun of(connectionId: String): State = states.getOrPut(connectionId) { State() }

    fun countRunningJobs(connectionId: String): Int = states[connectionId]?.runningJobs?.size ?: 0

    fun markUntrusted(connectionId: String, what: String) = mark(connectionId, Taint.Read(what, clock.now()))

    fun markStartedBeforeRestart(connectionIds: List<String>) = connectionIds.forEach { mark(it, Taint.BeforeRestart) }

    fun mark(connectionId: String, taint: Taint) {
        val s = of(connectionId)
        synchronized(s) {
            s.lastTaint = taint
            if (taint !is Taint.OtherDevice) s.localReads++
            s.untrustedReads++
        }
    }

    fun markJobRunning(connectionId: String, callId: String, runner: PeerInstance) { of(connectionId).runningJobs[callId] = runner }

    fun markJobEnded(connectionId: String, callId: String) { of(connectionId).runningJobs.remove(callId) }

    fun endJobsOf(peer: Peer) = states.values.forEach { s -> s.runningJobs.values.removeAll { it.peer == peer } }

    fun endJobsForConnection(connectionId: String) { states[connectionId]?.runningJobs?.clear() }

    fun endAllJobs() = states.values.forEach { it.runningJobs.clear() }

    fun forget(connectionId: String) { states.remove(connectionId) }
    fun clear() = states.clear()
}

class Policy(
    private val confirmer: Confirmer,
    private val sessions: Sessions,
    private val settings: Settings,
    private val clock: Clock,
) : Gate {

    override fun findEarlyRefusal(call: Call): CommandFailure? =
        if (call.command.name == AgentStatus.COMMAND) null else findAgentPauseRefusal(call.caller)

    fun findAgentPauseRefusal(caller: Caller): CommandFailure? =
        if (settings.isAgentPaused(caller.connectionId)) Reasons.fail(
            Reason.PAUSED, PausedText.buildAgentPaused(settings.ownerName, caller.clientName),
            "Nothing will work for this agent until they resume it in the Receptor app.",
        ) else null

    private fun findRefusalAfterAnswer(caller: Caller): CommandFailure? =
        findAgentPauseRefusal(caller) ?: if (settings.findAgent(caller.connectionId) == null) unknownAgent() else null

    override suspend fun admit(call: Call): CommandFailure? {
        findEarlyRefusal(call)?.let { return it }
        val tier = call.command.tierFor(call)
        if (tier == Tier.METADATA) return null
        val agent = settings.findAgent(call.caller.connectionId) ?: return unknownAgent()
        settings.ability(call)?.let { return it }
        findRefusalWithoutCode(agent, listOf(call))?.let { return it }
        if (!agent.canAct && tier.level >= Tier.ACT.level) return readOnly(call)
        call.command.findRefusalBeforeAsking(call)?.let { return it }
        if (call.command is CamPhoto) {
            val access = CameraAccess.forAgent(settings.findAgentRecord(call.caller.connectionId))
            if (access == CameraAccess.BLOCKED) return readOnly(call)
            call.cameraAccess = access
            val opening = call.command.sessions.reserve(call)
            call.command.checkAccess(call)
            if (opening && access == CameraAccess.ASK_SESSION) {
                ask(call, RequestKind.STEP)?.let { return it }
                call.command.checkAccess(call)
            }
            return null
        }
        if (agent.asksEveryStep && !takePreApproval(call)) ask(call, RequestKind.STEP)?.let { return it }
        if (tier == Tier.READ) return null
        if (tier == Tier.ACT || agent.asksEveryStep) return null

        if (takePreApproval(call)) return null
        val kind = call.command.outbound(call)
        if (kind != null && !call.command.alwaysAsks(call) && !shouldAsk(agent, kind, sessions.of(call.caller.connectionId))) {
            call.unaskedNotice = settings.prepareUnaskedNotice(call, kind)
            return null
        }
        return ask(call, if (kind != null) RequestKind.OUTBOUND else RequestKind.ALWAYS)
    }

    private fun takePreApproval(call: Call): Boolean =
        (call.caller.preApproved?.remove(buildApproval(call)) == true).also { if (it) call.isApprovedByOwner = true }

    private fun buildApproval(call: Call): String =
        listOfNotNull(commandLine(call), call.command.findApprovedState(call)).joinToString(APPROVAL_SEPARATOR)

    private fun findRefusalWithoutCode(agent: AgentSettings, calls: List<Call>): CommandFailure? {
        if (agent.code.runsCode) return null
        return calls.firstNotNullOfOrNull { it.command.findShellNeed(it) }?.let(NoShell::buildRefusal)
    }

    suspend fun askBatch(batch: Call, steps: List<Call>): CommandFailure? {
        findAgentPauseRefusal(batch.caller)?.let { return it }
        val agent = settings.findAgent(batch.caller.connectionId) ?: return unknownAgent()
        if (!agent.canAct && steps.any { it.command.tierFor(it).level >= Tier.ACT.level }) return readOnly(batch)
        findRefusalWithoutCode(agent, steps)?.let { return it }
        val session = sessions.of(batch.caller.connectionId)
        val askable = steps.filter { step ->
            val command = step.command
            !(command is MediaCommand && command.targetsSession) && command.findRefusalBeforeAsking(step) == null
        }
        val asking = if (agent.asksEveryStep) {
            askable.filter { it.command !is CamPhoto && it.command.tierFor(it) != Tier.METADATA }
        } else {
            askable.filter { s -> s.command !is CamPhoto && s.command.tierFor(s) == Tier.OUTBOUND && (s.command.alwaysAsks(s) || s.command.outbound(s).let { k -> k == null || shouldAsk(agent, k, session) }) }
        }
        if (asking.isEmpty()) return null
        if (asking.size > 20) return Reasons.fail(Reason.UNAVAILABLE, "A batch can ask about at most 20 steps; this one has ${asking.size}.", "Split it into smaller batches.")
        val described = asking.map { s ->
            val description = s.recordInputFailure.catchAndRecordFailure("Command description failed") { s.command.describe(s) }.getOrNull()
            RequestStep(steps.indexOfFirst { it === s } + 1, description, commandLine(s))
        }
        val kind = when {
            agent.asksEveryStep -> RequestKind.STEP
            asking.any { it.command.outbound(it) == null } -> RequestKind.ALWAYS
            else -> RequestKind.OUTBOUND
        }
        val answer = try {
            askOwner(batch.caller, { snapshot ->
                request(batch, kind, snapshot).copy(action = described.joinToString("\n") { it.command }, steps = described, description = null)
            })
        } catch (refusal: CommandFailure) {
            return refusal
        }
        findRefusalAfterAnswer(batch.caller)?.let { return it }
        return when (answer) {
            Answer.APPROVED -> {
                batch.caller.preApproved?.addAll(asking.map(::buildApproval))
                null
            }
            Answer.DECLINED -> Reasons.fail(Reason.DECLINED, "${settings.ownerName} said no on the phone. Nothing in the batch ran.", "Don't retry. Ask ${settings.ownerName} what they'd like instead.")
            Answer.NO_ANSWER -> Reasons.fail(Reason.NO_ANSWER, "${settings.ownerName} didn't answer on the phone within 2 minutes. Nothing in the batch ran.",
                "Tell ${settings.ownerName} you asked, and try once more when they say they're ready.")
            Answer.PAUSED -> paused()
        }
    }

    suspend fun admitMessagingAct(
        call: Call,
        canActWithoutAsking: Boolean,
        isMessagingAct: Boolean = call.command.isMessagingAct(call),
        describeAct: () -> MessagingAct? = { null },
    ): CommandFailure? {
        findAgentPauseRefusal(call.caller)?.let { return it }
        val agent = settings.findAgent(call.caller.connectionId) ?: return unknownAgent()
        if (!MessagingGate.shouldAsk(isMessagingAct, agent, canActWithoutAsking)) return null
        return ask(call.caller, { request(call, RequestKind.MESSAGING_ACT, it).copy(messagingAct = describeAct()) })
    }

    suspend fun admitView(caller: Caller, path: String): CommandFailure? {
        findAgentPauseRefusal(caller)?.let { return it }
        val agent = settings.findAgent(caller.connectionId) ?: return unknownAgent()
        if (!agent.asksEveryStep) return null
        return ask(caller, { buildRequest(caller, Tier.READ, "${ToolName.VIEW.key} $path", RequestKind.STEP, it).copy(viewPath = path) })
    }

    suspend fun admitPinUse(call: Call, askOwnerToTypePin: suspend (ConfirmRequest) -> Answer): CommandFailure? {
        findAgentPauseRefusal(call.caller)?.let { return it }
        return ask(call.caller, { request(call, RequestKind.STEP, it) }, askOwnerToTypePin)
    }

    private suspend fun ask(call: Call, kind: RequestKind): CommandFailure? =
        ask(call.caller, { request(call, kind, it) }, camera = call.command is CamPhoto).also { if (it == null) call.isApprovedByOwner = true }

    private suspend fun ask(
        caller: Caller,
        buildRequest: (Sessions.State.TaintSnapshot) -> ConfirmRequest,
        confirm: suspend (ConfirmRequest) -> Answer = confirmer::confirm,
        camera: Boolean = false,
    ): CommandFailure? {
        val owner = settings.ownerName
        val answer = try {
            askOwner(caller, buildRequest, confirm)
        } catch (refusal: CommandFailure) {
            return refusal
        }
        findRefusalAfterAnswer(caller)?.let { return it }
        return when (answer) {
            Answer.APPROVED -> null
            Answer.DECLINED -> Reasons.fail(Reason.DECLINED, "$owner said no on the phone.", "Don't retry. Ask $owner what they'd like instead.")
            Answer.NO_ANSWER -> if (camera) Reasons.fail(Reason.NO_ANSWER, "The camera request went unanswered.") else noAnswer()
            Answer.PAUSED -> paused()
        }
    }

    private fun shouldAsk(agent: AgentSettings, kind: Outbound, session: Sessions.State): Boolean =
        SendGate.shouldAsk(agent.asks(kind), agent.asksAfterReading, session.tainted)

    private fun readOnly(call: Call) = Reasons.fail(Reason.READ_ONLY, "This agent is set to Read only.",
        "${settings.ownerName} can change it in Receptor, on ${call.caller.clientName}'s page.")

    private fun unknownAgent() = Reasons.fail(Reason.UNAVAILABLE, "This connection has no mode on the phone.",
        "${settings.ownerName} can connect it again in Receptor.")

    private fun paused() = Reasons.fail(Reason.PAUSED, PausedText.buildReceptorPaused(settings.ownerName),
        "Nothing will work until they resume it in the Receptor app.")

    private fun noAnswer() = Reasons.fail(Reason.NO_ANSWER,
        "${settings.ownerName} didn't answer on the phone within 2 minutes. Nothing was done.",
        "Tell ${settings.ownerName} you asked, and try once more when they say they're ready.")

    private fun request(call: Call, kind: RequestKind, snapshot: Sessions.State.TaintSnapshot): ConfirmRequest {
        val base = buildRequest(call.caller, call.command.tierFor(call), commandLine(call), kind, snapshot)
        return base.copy(
            description = if (call.command is CamPhoto) Description("Use your camera") else call.recordInputFailure.catchAndRecordFailure("Command description failed") { call.command.describe(call) }.getOrNull(),
            startsCamera = call.command is CamPhoto,
            why = call.args.opt("why")?.take(140)?.lineSequence()?.firstOrNull()?.takeIf { base.provenance == null && it.isNotBlank() },
        )
    }

    private fun buildRequest(caller: Caller, tier: Tier, action: String, kind: RequestKind, snapshot: Sessions.State.TaintSnapshot): ConfirmRequest {
        val provenance = snapshot.shown?.let { shown ->
            val warning = shown.buildWarning(caller.clientName)
            val minutes = if (shown is Taint.Read) (clock.now() - shown.atMs) / 60_000 else 0
            warning + (if (minutes >= 2) " ($minutes min ago)" else "")
        }
        return ConfirmRequest(
            connectionId = caller.connectionId,
            clientName = caller.clientName,
            tier = tier,
            action = action,
            provenance = provenance,
            kind = kind,
            callId = caller.callId,
        )
    }

    private suspend fun askOwner(
        caller: Caller,
        buildRequest: (Sessions.State.TaintSnapshot) -> ConfirmRequest,
        confirm: suspend (ConfirmRequest) -> Answer = confirmer::confirm,
    ): Answer {
        val snapshot = sessions.of(caller.connectionId).snapshotTaint()
        val answer = askWithinLimit(caller.connectionId, Answer::isMiss) { confirm(buildRequest(snapshot)) }
        val session = sessions.of(caller.connectionId)
        if (answer == Answer.APPROVED) session.markSeenUpTo(snapshot.untrustedReads)
        if (answer == Answer.APPROVED || answer == Answer.DECLINED) session.lastAnsweredAt = clock.now()
        return answer
    }

    suspend fun <T> askWithinLimit(connectionId: String, isMiss: (T) -> Boolean, ask: suspend () -> T): T {
        val limit = sessions.of(connectionId).askLimit
        when (val start = limit.start(clock.now())) {
            is AskLimit.Start.Paused -> throw Reasons.fail(Reason.ASKING_PAUSED,
                "Several requests went unanswered or were declined. Requests are paused for ${start.minutesLeft} minutes.",
                "Stop and ask ${settings.ownerName} what they want.")
            AskLimit.Start.TooManyOpen -> throw Reasons.fail(Reason.BUSY,
                "${settings.ownerName} already has ${AskLimit.MAX_OPEN_REQUESTS} requests from this agent to answer.", "Wait for those answers, then try again.")
            AskLimit.Start.Opened -> Unit
        }
        var isMissed = true
        try {
            return ask().also { isMissed = isMiss(it) }
        } finally {
            limit.end(clock.now(), isMissed)
        }
    }

    companion object {
        const val ASK_TIMEOUT_MS = 2 * 60_000L

        private val WORDS_LEFT_OUT = setOf("why", "from-stdin")

        private const val APPROVAL_SEPARATOR = "\u0000"

        fun commandLine(call: Call): String {
            val words = Args.listWordsWithout(call.rawArgs, call.command.allOptions(), WORDS_LEFT_OUT)
            return ("receptor ${call.command.name} " + words.joinToString(" ") { quote(it) }).trim()
        }

        fun quote(arg: String): String =
            if (arg.isNotEmpty() && arg.all { it.isLetterOrDigit() || it in "-_./:=@,+%" }) arg
            else "'" + arg.replace("'", "'\\''") + "'"
    }
}
